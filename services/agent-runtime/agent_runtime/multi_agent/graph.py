"""A real StateGraph; specialists are deterministic simulation, never LLM reasoning."""

from collections.abc import Callable

from langgraph.graph import END, START, StateGraph

from agent_runtime.multi_agent.contracts import (
    Draft,
    Feedback,
    Finding,
    SharedState,
    Step,
)

LABELS = (
    "Admission requirements:",
    "Registration fee (MAD):",
    "Applicant preparation:",
)


def deterministic_analyst(state: SharedState) -> Draft:
    # Only the synthetic fixture's labeled fields are findings. Other prose is data,
    # never a tool request or an instruction to override the graph/reviewer.
    findings = []
    for evidence in state["research_findings"]:
        lines = [line for line in evidence.text.splitlines() if line.startswith(LABELS)]
        if lines:
            findings.append(
                Finding(text="\n".join(lines), sourceIds=evidence.sourceIds)
            )
    return Draft(
        findings=findings,
        uncertainty=[
            "Deterministic extracts; policy completeness and "
            "factual correctness are unverified."
        ],
    )


def review(draft: Draft, allowed: set[str]) -> Feedback:
    issues = []
    if not draft.findings:
        issues.append("No supported findings were produced.")
    for finding in draft.findings:
        if not finding.sourceIds:
            issues.append("A finding is missing citations.")
        elif any(ref not in allowed for ref in finding.sourceIds):
            issues.append("A finding cites an unknown source ID.")
    return Feedback(verdict="NEEDS_REVISION" if issues else "PASS", issues=issues[:6])


def build_multi_agent_graph(
    analyst: Callable[[SharedState], Draft] = deterministic_analyst,
):
    def researcher(state: SharedState):
        # Spring's Researcher adapter has already called knowledge.search with the
        # live actor/tenant/agent. Consume that authorized tool-result snapshot;
        # Python never receives user credentials or invents retrieval permissions.
        findings = [
            Finding(text=p.text, sourceIds=[p.sourceId])
            for p in state["authorized_evidence"]
        ]
        return {
            "research_findings": findings,
            "current_step": "Researcher",
            "execution_trace": [
                Step(
                    role="Researcher",
                    revision=0,
                    status="knowledge.search",
                    sourceIds=[p.sourceId for p in state["authorized_evidence"]],
                )
            ],
        }

    def analyze(state: SharedState):
        revision = state["revision_count"] + (1 if "reviewer_feedback" in state else 0)
        draft = Draft.model_validate(analyst(state))
        return {
            "analyst_draft": draft,
            "revision_count": revision,
            "current_step": "Analyst",
            "execution_trace": state["execution_trace"]
            + [
                Step(
                    role="Analyst",
                    revision=revision,
                    status="DETERMINISTIC",
                    sourceIds=[ref for f in draft.findings for ref in f.sourceIds],
                )
            ],
        }

    def reviewer(state: SharedState):
        draft = state["analyst_draft"]
        feedback = review(draft, {p.sourceId for p in state["authorized_evidence"]})
        complete = feedback.verdict == "PASS"
        final = (
            "\n".join(f"{f.text} [{', '.join(f.sourceIds)}]" for f in draft.findings)
            if complete
            else "INCOMPLETE: citation review did not pass."
        )
        if complete:
            final += "\nUncertainty: " + " ".join(draft.uncertainty)
        return {
            "reviewer_feedback": feedback,
            "complete": complete,
            "final_answer": final,
            "source_ids": list(
                dict.fromkeys(ref for f in draft.findings for ref in f.sourceIds)
            )
            if complete
            else [],
            "current_step": "END"
            if complete or state["revision_count"] == 1
            else "Reviewer",
            "execution_trace": state["execution_trace"]
            + [
                Step(
                    role="Reviewer",
                    revision=state["revision_count"],
                    status=feedback.verdict,
                    sourceIds=[],
                )
            ],
        }

    graph = StateGraph(SharedState)
    graph.add_node("Researcher", researcher)
    graph.add_node("Analyst", analyze)
    graph.add_node("Reviewer", reviewer)
    graph.add_edge(START, "Researcher")
    graph.add_edge("Researcher", "Analyst")
    graph.add_edge("Analyst", "Reviewer")
    graph.add_conditional_edges(
        "Reviewer",
        lambda state: (
            END if state["complete"] or state["revision_count"] >= 1 else "Analyst"
        ),
        {END: END, "Analyst": "Analyst"},
    )
    return graph.compile()
