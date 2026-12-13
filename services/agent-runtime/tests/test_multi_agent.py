"""Real offline StateGraph and authenticated transport; no provider calls."""

import asyncio
import json
import os
from pathlib import Path
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from agent_runtime.execution.contracts import Passage
from agent_runtime.main import create_app
from agent_runtime.multi_agent.contracts import Draft, Finding, MultiAgentRequest
from agent_runtime.multi_agent.graph import (
    build_multi_agent_graph,
    deterministic_analyst,
    review,
)

FIXTURE = json.loads(
    (
        Path(__file__).resolve().parents[3]
        / "evaluation/datasets/multi-agent-v1/admissions.json"
    ).read_text()
)
SECRET = "multi-agent-test-only-" + "x" * 32


def body():
    return {
        "runId": str(uuid4()),
        "correlationId": str(uuid4()),
        "question": FIXTURE["question"],
        "mode": "DETERMINISTIC",
        "passages": [{"sourceId": "S1", "text": FIXTURE["text"]}],
    }


def run(analyst=deterministic_analyst, passages=None):
    graph = build_multi_agent_graph(analyst)
    state = {
        "request_id": uuid4(),
        "original_question": FIXTURE["question"],
        "authorized_evidence": [Passage(sourceId="S1", text=FIXTURE["text"])]
        if passages is None
        else passages,
        "revision_count": 0,
        "execution_trace": [],
    }
    return asyncio.run(graph.ainvoke(state, {"recursion_limit": 6, "callbacks": []}))


def test_three_roles_shared_state_grounded_output_and_no_action_from_untrusted_text():
    state = run()
    assert [step.role for step in state["execution_trace"]] == [
        "Researcher",
        "Analyst",
        "Reviewer",
    ]
    assert state["reviewer_feedback"].verdict == "PASS"
    assert state["complete"] and state["current_step"] == "END"
    assert state["source_ids"] == ["S1"] and state["revision_count"] == 0
    assert "250 per applicant" in state["final_answer"]
    assert (
        "passport" in state["final_answer"]
        and "original documents" in state["final_answer"]
    )
    assert "execute a business action" not in state["final_answer"]
    assert "factual correctness are unverified" in state["final_answer"]
    assert state["original_question"] == FIXTURE["question"]


def test_invalid_citation_is_rejected_then_single_revision_passes():
    def initially_invalid(state):
        assert state["research_findings"][0].sourceIds == ["S1"]
        if "reviewer_feedback" not in state:
            return Draft(
                findings=[Finding(text="Invalid proposed finding", sourceIds=["S99"])],
                uncertainty=[],
            )
        assert state["reviewer_feedback"].verdict == "NEEDS_REVISION"
        return deterministic_analyst(state)

    state = run(initially_invalid)
    assert [s.role for s in state["execution_trace"]] == [
        "Researcher",
        "Analyst",
        "Reviewer",
        "Analyst",
        "Reviewer",
    ]
    assert [s.status for s in state["execution_trace"] if s.role == "Reviewer"] == [
        "NEEDS_REVISION",
        "PASS",
    ]
    assert state["revision_count"] == 1 and state["complete"]
    assert "S99" not in state["source_ids"] and "S99" not in state["final_answer"]
    if os.environ.get("MULTI_AGENT_REVISION_REPORT"):
        Path(os.environ["MULTI_AGENT_REVISION_REPORT"]).write_text(
            json.dumps(
                {
                    "mode": "DETERMINISTIC",
                    "scenario": "Invalid S99 citation rejected; one revision",
                    "trace": [step.model_dump() for step in state["execution_trace"]],
                    "revisionCount": state["revision_count"],
                    "complete": state["complete"],
                    "finalAnswer": state["final_answer"],
                    "sourceIds": state["source_ids"],
                    "limitation": "Citation membership is not factual verification.",
                },
                indent=2,
            )
            + "\n"
        )


def test_persistent_invalid_or_missing_citations_stop_incomplete_after_one_revision():
    for references in (["S99"], []):
        state = run(
            lambda _, references=references: Draft(
                findings=[Finding(text="Unsupported", sourceIds=references)],
                uncertainty=[],
            )
        )
        assert state["revision_count"] == 1 and len(state["execution_trace"]) == 5
        assert state["reviewer_feedback"].verdict == "NEEDS_REVISION"
        assert not state["complete"] and state["source_ids"] == []
        assert state["final_answer"].startswith("INCOMPLETE:")
    empty = run(passages=[])
    assert not empty["complete"] and empty["revision_count"] == 1


def test_reviewer_checks_references_not_factual_truth():
    assert (
        review(
            Draft(
                findings=[Finding(text="Unverified factual claim", sourceIds=["S1"])],
                uncertainty=[],
            ),
            {"S1"},
        ).verdict
        == "PASS"
    )


def test_internal_route_auth_strict_contract_simulated_result_and_shared_admission(
    monkeypatch,
):
    monkeypatch.setenv("EXECUTION_INTERNAL_SECRET", SECRET)
    with TestClient(create_app()) as client:
        endpoint = "/internal/executions/multi-agent"
        assert client.post(endpoint, json=body()).status_code == 401
        headers = {"X-Execution-Secret": SECRET}
        payload = body()
        response = client.post(endpoint, json=payload, headers=headers)
        assert response.status_code == 200
        result = response.json()
        assert result["mode"] == "DETERMINISTIC" and result["complete"]
        assert result["requestId"] == payload["runId"] and len(result["trace"]) == 3
        assert result["reviewerFeedback"]["verdict"] == "PASS"
        forged = {**payload, "tenantId": str(uuid4())}
        assert client.post(endpoint, json=forged, headers=headers).status_code == 400
        assert (
            client.post(
                endpoint, content=b"x" * (128 * 1024 + 1), headers=headers
            ).status_code
            == 413
        )
        assert (
            client.post(
                endpoint, json={**payload, "mode": "REAL_MODEL"}, headers=headers
            ).status_code
            == 503
        )
        service = client.app.state.executions
        while service.slots.acquire(blocking=False):
            pass
        try:
            assert (
                client.post(endpoint, json=payload, headers=headers).status_code == 503
            )
        finally:
            service.slots.release()
            service.slots.release()


@pytest.mark.parametrize(
    "mutation",
    [
        {"question": " "},
        {"question": "x" * 1001},
        {"mode": "AUTO"},
        {"passages": [{"sourceId": "S99", "text": "x"}]},
    ],
)
def test_handoff_rejects_invalid_context(mutation):
    with pytest.raises(ValidationError):
        MultiAgentRequest.model_validate_json(json.dumps({**body(), **mutation}))
