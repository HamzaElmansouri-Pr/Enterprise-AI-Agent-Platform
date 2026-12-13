import asyncio
import os
import threading

from langsmith import tracing_context

from agent_runtime.execution.contracts import ExecutionFailure, ExecutionRequest
from agent_runtime.execution.graph import build_graph
from agent_runtime.execution.provider import configured_provider
from agent_runtime.multi_agent.contracts import MultiAgentRequest
from agent_runtime.multi_agent.graph import build_multi_agent_graph
from agent_runtime.operations import secret
from agent_runtime.proposals.contracts import ProposalRequest
from agent_runtime.proposals.graph import build_proposal_graph


class ExecutionService:
    def __init__(self):
        self.secret = secret("EXECUTION_INTERNAL_SECRET")
        if self.secret and (
            not 32 <= len(self.secret) <= 128
            or any(not 33 <= ord(c) <= 126 for c in self.secret)
            or self.secret == secret("EMBEDDING_SECRET")
        ):
            raise ValueError("Invalid dedicated execution secret")
        self.slots = threading.BoundedSemaphore(
            1 if os.environ.get("EXECUTION_PROVIDER") == "ollama" else 2
        )
        provider = configured_provider()
        self.graph = build_graph(provider)
        self.proposal_graph = build_proposal_graph(provider)
        self.multi_agent_graph = build_multi_agent_graph()

    async def execute(self, request: ExecutionRequest, provider_key=""):
        if not self.slots.acquire(blocking=False):
            raise ExecutionFailure("EXECUTION_BUSY", 503)
        try:
            # LangGraph's transitive tracer must not export private state, even if
            # a host inherited tracing environment settings. No trace backend is used.
            with tracing_context(enabled=False):
                async with asyncio.timeout(45):
                    graph = self.graph
                    if os.environ.get("EXECUTION_PROVIDER") == "gemini":
                        from agent_runtime.execution.gemini import GeminiProvider

                        graph = build_graph(
                            GeminiProvider(
                                provider_key,
                                run_id=request.runId,
                                correlation_id=request.correlationId,
                            )
                        )
                    elif provider_key:
                        raise ExecutionFailure("MODEL_UNAVAILABLE", 503)
                    state = await graph.ainvoke(
                        {"request": request}, {"recursion_limit": 5, "callbacks": []}
                    )
            completion = state["completion"]
            return {
                "answer": completion.result.answer,
                "sourceIds": state["source_ids"],
                "modelId": completion.modelId,
                "usage": completion.usage.model_dump(),
            }
        except TimeoutError:
            raise ExecutionFailure("PROVIDER_TIMEOUT", 504) from None
        finally:
            self.slots.release()

    async def propose(self, request: ProposalRequest, provider_key=""):
        # Same slots as ordinary answers; no second paid concurrency allowance.
        if not self.slots.acquire(blocking=False):
            raise ExecutionFailure("EXECUTION_BUSY", 503)
        try:
            with tracing_context(enabled=False):
                async with asyncio.timeout(45):
                    graph = self.proposal_graph
                    if os.environ.get("EXECUTION_PROVIDER") == "gemini":
                        from agent_runtime.execution.gemini import GeminiProvider

                        graph = build_proposal_graph(
                            GeminiProvider(
                                provider_key,
                                run_id=request.runId,
                                correlation_id=request.correlationId,
                            )
                        )
                    elif provider_key:
                        raise ExecutionFailure("MODEL_UNAVAILABLE", 503)
                    state = await graph.ainvoke(
                        {"request": request}, {"recursion_limit": 5, "callbacks": []}
                    )
            completion = state["completion"]
            return {
                "proposal": state["proposal"].model_dump(),
                "modelId": completion.modelId,
                "usage": completion.usage.model_dump(),
            }
        except TimeoutError:
            raise ExecutionFailure("PROVIDER_TIMEOUT", 504) from None
        finally:
            self.slots.release()

    async def orchestrate(self, request: MultiAgentRequest):
        if request.mode != "DETERMINISTIC":
            raise ExecutionFailure("REAL_MODEL_DEFERRED", 503)
        if not self.slots.acquire(blocking=False):
            raise ExecutionFailure("EXECUTION_BUSY", 503)
        try:
            with tracing_context(enabled=False):
                async with asyncio.timeout(10):
                    state = await self.multi_agent_graph.ainvoke(
                        {
                            "request_id": request.runId,
                            "original_question": request.question,
                            "authorized_evidence": request.passages,
                            "revision_count": 0,
                            "execution_trace": [],
                        },
                        {"recursion_limit": 6, "callbacks": []},
                    )
            return {
                "requestId": str(request.runId),
                "mode": "DETERMINISTIC",
                "researcherOutput": [
                    f.model_dump() for f in state["research_findings"]
                ],
                "analystOutput": state["analyst_draft"].model_dump(),
                "reviewerFeedback": state["reviewer_feedback"].model_dump(),
                "finalAnswer": state["final_answer"],
                "sourceIds": state["source_ids"],
                "complete": state["complete"],
                "revisionCount": state["revision_count"],
                "currentStep": state["current_step"],
                "trace": [step.model_dump() for step in state["execution_trace"]],
            }
        except TimeoutError:
            raise ExecutionFailure("PROVIDER_TIMEOUT", 504) from None
        finally:
            self.slots.release()
