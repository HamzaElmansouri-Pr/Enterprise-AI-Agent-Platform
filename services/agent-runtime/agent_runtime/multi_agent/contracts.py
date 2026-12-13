from typing import Annotated, Literal, TypedDict
from uuid import UUID

from pydantic import Field, model_validator

from agent_runtime.execution.contracts import Passage, PrivateModel


class MultiAgentRequest(PrivateModel):
    runId: UUID
    correlationId: UUID
    question: Annotated[str, Field(min_length=1, max_length=1000)]
    mode: Literal["DETERMINISTIC", "REAL_MODEL"]
    passages: Annotated[list[Passage], Field(max_length=3)]

    @model_validator(mode="after")
    def validate_context(self):
        if not self.question.strip() or "\0" in self.question:
            raise ValueError("invalid question")
        if len({p.sourceId for p in self.passages}) != len(self.passages):
            raise ValueError("duplicate evidence")
        for value in [self.question, *(p.text for p in self.passages)]:
            value.encode("utf-8", errors="strict")
            if not value.strip() or "\0" in value:
                raise ValueError("invalid context")
        return self


class Finding(PrivateModel):
    text: Annotated[str, Field(min_length=1, max_length=1200)]
    sourceIds: Annotated[list[str], Field(max_length=3)]


class Draft(PrivateModel):
    findings: Annotated[list[Finding], Field(max_length=3)]
    uncertainty: Annotated[list[str], Field(max_length=3)]


class Feedback(PrivateModel):
    verdict: Literal["PASS", "NEEDS_REVISION"]
    issues: Annotated[list[str], Field(max_length=6)]


class Step(PrivateModel):
    role: Literal["Researcher", "Analyst", "Reviewer"]
    revision: Annotated[int, Field(ge=0, le=1)]
    status: str
    sourceIds: Annotated[list[str], Field(max_length=9)]


class SharedState(TypedDict, total=False):
    request_id: UUID
    original_question: str
    authorized_evidence: list[Passage]
    research_findings: list[Finding]
    analyst_draft: Draft
    reviewer_feedback: Feedback
    final_answer: str
    current_step: str
    revision_count: int
    execution_trace: list[Step]
    complete: bool
    source_ids: list[str]
