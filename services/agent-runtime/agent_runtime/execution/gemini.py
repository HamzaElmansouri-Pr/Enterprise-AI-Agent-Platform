"""Fixed Gemini REST adapter; tenant credential supplied only by trusted transport."""

import asyncio
import json
import logging
import os

import httpx

from agent_runtime.execution.contracts import (
    Answer,
    Completion,
    ExecutionFailure,
    Usage,
)
from agent_runtime.execution.json_output import strict_json
from agent_runtime.proposals.contracts import ProposalCompletion, ToolProposal

for _logger in ("httpx", "httpcore"):
    logging.getLogger(_logger).setLevel(logging.CRITICAL + 1)
    logging.getLogger(_logger).disabled = True

MODEL = "gemini-3.1-flash-lite"
URL = (
    "https://generativelanguage.googleapis.com/v1beta/models/"
    + MODEL
    + ":generateContent"
)


class GeminiProvider:
    def __init__(self, api_key="", *, run_id=None, correlation_id=None):
        self.key = api_key
        self.run_id = run_id
        self.correlation_id = correlation_id
        try:
            self.tokens = int(os.environ.get("EXECUTION_MAX_OUTPUT_TOKENS", "800"))
            self.timeout = float(
                os.environ.get("EXECUTION_PROVIDER_TIMEOUT_SECONDS", "30")
            )
        except ValueError:
            self.tokens, self.timeout = 0, 0

    async def complete(self, messages):
        return await self._request(messages, Answer, Completion)

    async def propose(self, messages):
        return await self._request(messages, ToolProposal, ProposalCompletion)

    async def _request(self, messages, schema, completion):
        if (
            not 20 <= len(self.key) <= 256
            or any(ord(c) < 33 or ord(c) > 126 for c in self.key)
            or not 1 <= self.tokens <= 800
            or not 1 <= self.timeout <= 40
        ):
            raise ExecutionFailure("MODEL_UNAVAILABLE", 503)
        payload = {
            "systemInstruction": {
                "parts": [
                    {"text": m["content"]} for m in messages if m["role"] == "system"
                ]
            },
            "contents": [
                {
                    "role": "user",
                    "parts": [
                        {"text": m["content"]}
                        for m in messages
                        if m["role"] != "system"
                    ],
                }
            ],
            "generationConfig": {
                "candidateCount": 1,
                "maxOutputTokens": self.tokens,
                "responseMimeType": "application/json",
                "responseJsonSchema": schema.model_json_schema(),
                "thinkingConfig": {
                    "thinkingLevel": "MINIMAL",
                    "includeThoughts": False,
                },
            },
        }
        if len(json.dumps(payload, ensure_ascii=False).encode()) > 128 * 1024:
            raise ExecutionFailure("CONTEXT_LIMIT", 400)
        usage = None
        try:
            async with asyncio.timeout(self.timeout):
                async with httpx.AsyncClient(
                    transport=httpx.AsyncHTTPTransport(retries=0),
                    timeout=self.timeout,
                    trust_env=False,
                    follow_redirects=False,
                ) as client:
                    logging.getLogger(__name__).info(
                        "gemini_dispatch run_id=%s correlation_id=%s model=%s",
                        self.run_id,
                        self.correlation_id,
                        MODEL,
                    )
                    async with client.stream(
                        "POST", URL, headers={"x-goog-api-key": self.key}, json=payload
                    ) as response:
                        if response.status_code in (401, 403, 404, 429, 503):
                            raise ExecutionFailure("MODEL_UNAVAILABLE", 503)
                        if response.status_code == 504:
                            raise ExecutionFailure("PROVIDER_TIMEOUT", 504)
                        if response.status_code != 200:
                            raise ExecutionFailure("PROVIDER_UNAVAILABLE", 502)
                        raw = bytearray()
                        async for chunk in response.aiter_bytes():
                            raw.extend(chunk)
                            if len(raw) > 64 * 1024:
                                raise ValueError("Oversized response")
            data = strict_json(raw)
            if data.get("modelVersion") != MODEL or data.get("promptFeedback", {}).get(
                "blockReason"
            ):
                raise ValueError("Unexpected model or blocked response")
            counts = data.get("usageMetadata", {})
            visible, thought = (
                counts.get("candidatesTokenCount"),
                counts.get("thoughtsTokenCount"),
            )
            if thought is not None and (
                type(thought) is not int or not 0 <= thought <= self.tokens
            ):
                raise ValueError("Invalid thought usage")
            output = visible
            if thought is not None and visible is not None:
                if type(visible) is not int:
                    raise ValueError("Invalid output usage")
                output += thought
            measured = Usage(
                inputTokens=counts.get("promptTokenCount"), outputTokens=output
            )
            if (
                measured.outputTokens is not None
                and measured.outputTokens > self.tokens
            ):
                raise ValueError("Output budget exceeded")
            usage = measured
            candidates = data["candidates"]
            if len(candidates) != 1 or candidates[0]["finishReason"] != "STOP":
                raise ValueError("Incomplete response")
            content = candidates[0]["content"]
            parts = content["parts"]
            if content.get("role") != "model" or not 1 <= len(parts) <= 8:
                raise ValueError("Invalid content")
            for part in parts:
                if not set(part) <= {"text", "thoughtSignature"} or not isinstance(
                    part.get("text"), str
                ):
                    raise ValueError("Unexpected output part")
            result = schema.model_validate(
                strict_json("".join(p["text"] for p in parts))
            )
            return completion(result=result, modelId=MODEL, usage=usage)
        except (TimeoutError, httpx.TimeoutException):
            raise ExecutionFailure("PROVIDER_TIMEOUT", 504) from None
        except httpx.HTTPError:
            raise ExecutionFailure("PROVIDER_UNAVAILABLE", 502) from None
        except (
            ValueError,
            KeyError,
            TypeError,
            AttributeError,
            RecursionError,
            UnicodeError,
        ):
            raise ExecutionFailure(
                "INVALID_MODEL_OUTPUT",
                502,
                model_id=MODEL if usage is not None else None,
                usage=usage,
            ) from None
