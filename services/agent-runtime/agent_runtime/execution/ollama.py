"""Explicit local CPU adapter; fixed Unix transport, no URL/proxy/fallback."""

import asyncio
import json
import os

import httpx
from pydantic import ValidationError

from agent_runtime.execution.contracts import (
    Answer,
    Completion,
    ExecutionFailure,
    Usage,
)
from agent_runtime.execution.json_output import strict_json
from agent_runtime.proposals.contracts import ProposalCompletion, ToolProposal

LOCAL_MODEL = "qwen3:8b"
LOCAL_MODEL_ID = "ollama:qwen3:8b"
LOCAL_DIGEST = "500a1f067a9f782620b40bee6f7b0c89e17ae61f686b92c24933e4ca4b2b8b41"
SOCKET = "/run/eaap-ollama/ollama.sock"
MAX_RESPONSE = 64 * 1024


class OllamaProvider:
    def __init__(self):
        self.model = os.environ.get("OLLAMA_MODEL", "")
        try:
            self.tokens = int(os.environ.get("OLLAMA_MAX_OUTPUT_TOKENS", "128"))
            self.timeout = float(
                os.environ.get("EXECUTION_PROVIDER_TIMEOUT_SECONDS", "40")
            )
        except ValueError:
            self.tokens, self.timeout = 0, 0

    async def complete(self, messages):
        return await self._request(messages, Answer, Completion)

    async def propose(self, messages):
        return await self._request(messages, ToolProposal, ProposalCompletion)

    async def _request(self, messages, schema, completion):
        if (
            self.model != LOCAL_MODEL
            or not 1 <= self.tokens <= 256
            or not 1 <= self.timeout <= 40
        ):
            raise ExecutionFailure("MODEL_UNAVAILABLE", 503)
        # Native chat has no developer role. Tenant configuration stays explicitly
        # subordinate user data; never elevate it into platform/system instructions.
        native = [
            dict(message, role="user")
            if message["role"] == "developer"
            else dict(message)
            for message in messages
        ]
        format_schema = schema.model_json_schema()
        # UTF-8 bytes conservatively bound byte-fallback tokens. Reserve >1900 of
        # 8192 tokens for template, schema framing and <=256 output. No truncation.
        if (
            len(json.dumps(native, ensure_ascii=False).encode())
            + len(json.dumps(format_schema).encode())
            > 6000
        ):
            raise ExecutionFailure("CONTEXT_LIMIT", 400)
        payload = {
            "model": self.model,
            "messages": native,
            "format": format_schema,
            "stream": False,
            "think": False,
            "keep_alive": "2m",
            "options": {
                "num_ctx": 8192,
                "num_predict": self.tokens,
                "num_thread": 4,
                "num_gpu": 0,
                "temperature": 0,
                "seed": 16,
            },
        }
        try:
            async with asyncio.timeout(self.timeout):
                async with httpx.AsyncClient(
                    transport=httpx.AsyncHTTPTransport(uds=SOCKET, retries=0),
                    trust_env=False,
                    follow_redirects=False,
                    timeout=self.timeout,
                ) as client:
                    async with client.stream(
                        "POST", "http://ollama/api/chat", json=payload
                    ) as response:
                        if response.status_code == 504:
                            raise ExecutionFailure("PROVIDER_TIMEOUT", 504)
                        if response.status_code != 200:
                            raise ExecutionFailure(
                                "MODEL_UNAVAILABLE"
                                if response.status_code in (404, 503)
                                else "PROVIDER_UNAVAILABLE",
                                503 if response.status_code in (404, 503) else 502,
                            )
                        raw = bytearray()
                        async for chunk in response.aiter_bytes():
                            raw.extend(chunk)
                            if len(raw) > MAX_RESPONSE:
                                raise ValueError("Oversized response")
            data = strict_json(raw)
            if not isinstance(data, dict):
                raise ValueError("Invalid response object")
            if (
                data.get("model") != self.model
                or data.get("done") is not True
                or data.get("done_reason") != "stop"
            ):
                raise ValueError("Incomplete or unexpected model")
            message = data["message"]
            if not isinstance(message, dict):
                raise ValueError("Invalid message object")
            if (
                message.get("role") != "assistant"
                or message.get("tool_calls")
                or message.get("thinking")
            ):
                raise ValueError("Unexpected output")
            result = schema.model_validate(strict_json(message["content"]))
            usage = Usage(
                inputTokens=data.get("prompt_eval_count"),
                outputTokens=data.get("eval_count"),
            )
            if usage.outputTokens is not None and usage.outputTokens > self.tokens:
                raise ValueError("Output exceeds budget")
            return completion(result=result, modelId=LOCAL_MODEL_ID, usage=usage)
        except (TimeoutError, httpx.TimeoutException):
            raise ExecutionFailure("PROVIDER_TIMEOUT", 504) from None
        except httpx.HTTPError:
            raise ExecutionFailure("PROVIDER_UNAVAILABLE", 502) from None
        except (
            ValueError,
            KeyError,
            TypeError,
            ValidationError,
            UnicodeError,
            RecursionError,
        ):
            raise ExecutionFailure("INVALID_MODEL_OUTPUT", 502) from None
