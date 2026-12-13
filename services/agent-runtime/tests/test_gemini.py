"""Native Gemini contracts over mock transport. No hosted calls or real secrets."""

import asyncio
import json
from copy import deepcopy
from uuid import uuid4

import httpx
import pytest

from agent_runtime.execution.contracts import ExecutionFailure, ExecutionRequest
from agent_runtime.execution.gemini import MODEL, URL, GeminiProvider
from agent_runtime.execution.service import ExecutionService

CLIENT = httpx.AsyncClient
KEY = "synthetic-test-credential-123456789"
MESSAGES = [
    {"role": "system", "content": "Trusted platform rules"},
    {"role": "developer", "content": "Tenant instructions"},
    {"role": "user", "content": "Passport? S1: passport required"},
]


def native():
    return {
        "modelVersion": MODEL,
        "candidates": [
            {
                "finishReason": "STOP",
                "content": {
                    "role": "model",
                    "parts": [
                        {
                            "text": json.dumps(
                                {
                                    "answer": "A passport is required.",
                                    "sourceIds": ["S1"],
                                }
                            )
                        }
                    ],
                },
            }
        ],
        "usageMetadata": {
            "promptTokenCount": 123,
            "candidatesTokenCount": 20,
            "thoughtsTokenCount": 3,
        },
    }


def setup(monkeypatch, handler):
    def client(**kwargs):
        assert kwargs["trust_env"] is False
        assert kwargs["follow_redirects"] is False
        assert kwargs["timeout"] <= 40
        kwargs["transport"] = httpx.MockTransport(handler)
        return CLIENT(**kwargs)

    monkeypatch.setattr(httpx, "AsyncClient", client)


def test_native_schema_fixed_endpoint_and_private_credential(monkeypatch):
    calls = []

    def handler(request):
        assert str(request.url) == URL
        assert request.headers["x-goog-api-key"] == KEY
        body = json.loads(request.content)
        assert KEY not in request.content.decode()
        assert body["systemInstruction"]["parts"] == [{"text": MESSAGES[0]["content"]}]
        assert body["contents"][0]["parts"][0]["text"] == "Tenant instructions"
        assert (
            body["generationConfig"]["responseJsonSchema"]["additionalProperties"]
            is False
        )
        assert body["generationConfig"]["thinkingConfig"]["thinkingLevel"] == "MINIMAL"
        assert "tools" not in body
        calls.append(1)
        return httpx.Response(200, json=native())

    setup(monkeypatch, handler)
    result = asyncio.run(GeminiProvider(KEY).complete(MESSAGES))
    assert result.modelId == MODEL and result.usage.outputTokens == 23
    assert result.usage.inputTokens == 123 and calls == [1]


@pytest.mark.parametrize(
    "mutate",
    [
        lambda d: d.update(modelVersion="arbitrary"),
        lambda d: d.update(promptFeedback={"blockReason": "SAFETY"}),
        lambda d: d["candidates"][0].update(finishReason="MAX_TOKENS"),
        lambda d: d["candidates"][0]["content"]["parts"][0].update(
            functionCall={"name": "execute"}
        ),
        lambda d: d["candidates"][0]["content"]["parts"][0].update(
            text='{"answer":"x","answer":"y","sourceIds":["S1"]}'
        ),
        lambda d: d["usageMetadata"].update(candidatesTokenCount=True),
        lambda d: d["usageMetadata"].update(candidatesTokenCount=801),
        lambda d: d["usageMetadata"].update(thoughtsTokenCount=-1),
        lambda d: d.update(candidates=[]),
    ],
)
def test_untrusted_output_rejected(monkeypatch, mutate):
    data = deepcopy(native())
    mutate(data)
    setup(monkeypatch, lambda _: httpx.Response(200, json=data))
    with pytest.raises(ExecutionFailure, match="INVALID_MODEL_OUTPUT"):
        asyncio.run(GeminiProvider(KEY).complete(MESSAGES))


@pytest.mark.parametrize(
    "status,code",
    [
        (401, "MODEL_UNAVAILABLE"),
        (403, "MODEL_UNAVAILABLE"),
        (429, "MODEL_UNAVAILABLE"),
        (503, "MODEL_UNAVAILABLE"),
        (504, "PROVIDER_TIMEOUT"),
        (302, "PROVIDER_UNAVAILABLE"),
    ],
)
def test_safe_failures_no_retry_no_body_echo(monkeypatch, status, code):
    calls = []

    def handler(_):
        calls.append(1)
        return httpx.Response(status, text=KEY)

    setup(monkeypatch, handler)
    with pytest.raises(ExecutionFailure, match=code) as error:
        asyncio.run(GeminiProvider(KEY).complete(MESSAGES))
    assert KEY not in str(error.value) and calls == [1]


def test_missing_key_never_uses_environment_fallback(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", KEY)
    setup(monkeypatch, lambda _: pytest.fail("No request without tenant key"))
    with pytest.raises(ExecutionFailure, match="MODEL_UNAVAILABLE"):
        asyncio.run(GeminiProvider().complete(MESSAGES))


def test_parallel_tenants_do_not_share_credentials_and_graph_checks_sources(
    monkeypatch,
):
    monkeypatch.setenv("EXECUTION_PROVIDER", "gemini")
    seen = []

    def handler(request):
        seen.append(request.headers["x-goog-api-key"])
        return httpx.Response(200, json=native())

    setup(monkeypatch, handler)
    service = ExecutionService()
    request = ExecutionRequest(
        runId=uuid4(),
        correlationId=uuid4(),
        instructions="Help",
        message="Passport?",
        passages=[{"sourceId": "S1", "text": "Passport required"}],
    )

    async def run():
        return await asyncio.gather(
            service.execute(request, KEY), service.execute(request, KEY + "other")
        )

    results = asyncio.run(run())
    assert sorted(seen) == sorted([KEY, KEY + "other"])
    assert all(r["sourceIds"] == ["S1"] for r in results)
    assert KEY not in str(request)


def test_proposal_uses_existing_inert_schema(monkeypatch):
    def handler(request):
        schema = json.loads(request.content)["generationConfig"]["responseJsonSchema"]
        assert "toolName" in schema["properties"]
        data = native()
        data["candidates"][0]["content"]["parts"][0]["text"] = json.dumps(
            {
                "toolName": "admissions.create_followup_task",
                "arguments": {
                    "title": "Check passport",
                    "description": "Ask admissions to review.",
                    "priority": "NORMAL",
                },
                "rationale": "Human review is required.",
            }
        )
        return httpx.Response(200, json=data)

    setup(monkeypatch, handler)
    result = asyncio.run(GeminiProvider(KEY).propose(MESSAGES))
    assert result.result.toolName == "admissions.create_followup_task"
    assert result.modelId == MODEL


def test_timeout_and_oversized_body_are_bounded(monkeypatch):
    calls = []

    def timeout(request):
        calls.append(1)
        raise httpx.ReadTimeout("private-body", request=request)

    setup(monkeypatch, timeout)
    with pytest.raises(ExecutionFailure, match="PROVIDER_TIMEOUT"):
        asyncio.run(GeminiProvider(KEY).complete(MESSAGES))
    assert calls == [1]
    setup(monkeypatch, lambda _: httpx.Response(200, content=b"x" * 65537))
    with pytest.raises(ExecutionFailure, match="INVALID_MODEL_OUTPUT"):
        asyncio.run(GeminiProvider(KEY).complete(MESSAGES))


def test_invalid_answer_retains_only_valid_actual_usage_metadata(monkeypatch):
    data = native()
    data["candidates"][0]["content"]["parts"][0]["text"] = "not JSON"
    setup(monkeypatch, lambda _: httpx.Response(200, json=data))
    with pytest.raises(ExecutionFailure) as error:
        asyncio.run(GeminiProvider(KEY).complete(MESSAGES))
    assert error.value.code == "INVALID_MODEL_OUTPUT"
    assert error.value.model_id == MODEL
    assert error.value.usage.inputTokens == 123
    assert error.value.usage.outputTokens == 23


def test_dispatch_log_is_correlated_and_never_contains_credentials_or_prompts(
    monkeypatch, caplog
):
    import logging

    setup(monkeypatch, lambda _: httpx.Response(200, json=native()))
    run, correlation = uuid4(), uuid4()
    with caplog.at_level(logging.INFO, logger="agent_runtime.execution.gemini"):
        asyncio.run(
            GeminiProvider(KEY, run_id=run, correlation_id=correlation).complete(
                MESSAGES
            )
        )
    assert str(run) in caplog.text and str(correlation) in caplog.text
    assert caplog.text.count("gemini_dispatch") == 1
    assert KEY not in caplog.text
    assert "Passport?" not in caplog.text
