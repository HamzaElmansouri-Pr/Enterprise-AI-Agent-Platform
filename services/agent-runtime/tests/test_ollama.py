"""Deterministic local HTTP contracts; no model, host socket or paid calls."""

import asyncio
import json

import httpx
import pytest

from agent_runtime.execution.contracts import ExecutionFailure
from agent_runtime.execution.ollama import LOCAL_MODEL_ID, OllamaProvider
from agent_runtime.execution.provider import OpenAIProvider, configured_provider
from agent_runtime.execution.relay import validate

ORIGINAL_CLIENT = httpx.AsyncClient

MESSAGES = [
    {"role": "system", "content": "Platform rules"},
    {"role": "developer", "content": "Subordinate tenant configuration"},
    {
        "role": "user",
        "content": "S1: Registration requires a passport. What is required?",
    },
]


def response():
    return {
        "model": "qwen3:8b",
        "done": True,
        "done_reason": "stop",
        "message": {
            "role": "assistant",
            "content": json.dumps({"answer": "A passport.", "sourceIds": ["S1"]}),
        },
        "prompt_eval_count": 80,
        "eval_count": 20,
    }


def transport(monkeypatch, handler):
    original = ORIGINAL_CLIENT
    monkeypatch.setenv("OLLAMA_MODEL", "qwen3:8b")

    def client(**kwargs):
        assert kwargs["trust_env"] is False and kwargs["follow_redirects"] is False
        assert kwargs["timeout"] <= 40
        kwargs["transport"] = httpx.MockTransport(handler)
        return original(**kwargs)

    monkeypatch.setattr(httpx, "AsyncClient", client)


def test_explicit_factory_preserves_default_and_fails_unknown(monkeypatch):
    monkeypatch.delenv("EXECUTION_PROVIDER", raising=False)
    assert isinstance(configured_provider(), OpenAIProvider)
    monkeypatch.setenv("EXECUTION_PROVIDER", "ollama")
    assert isinstance(configured_provider(), OllamaProvider)
    monkeypatch.setenv("EXECUTION_PROVIDER", "arbitrary")
    with pytest.raises(ValueError):
        configured_provider()


def test_native_chat_schema_fixed_url_options_and_real_usage(monkeypatch):
    calls = []

    def handler(request):
        assert str(request.url) == "http://ollama/api/chat"
        body = json.loads(request.content)
        validate(body)
        assert body["format"]["additionalProperties"] is False
        assert body["messages"][0] == MESSAGES[0]
        assert body["messages"][1]["role"] == "user"
        assert not body["think"] and not body["stream"]
        calls.append(body)
        return httpx.Response(200, json=response())

    transport(monkeypatch, handler)
    result = asyncio.run(OllamaProvider().complete(MESSAGES))
    assert result.modelId == LOCAL_MODEL_ID and result.result.sourceIds == ["S1"]
    assert result.usage.inputTokens == 80 and result.usage.outputTokens == 20
    assert len(calls) == 1


@pytest.mark.parametrize(
    "mutation",
    [
        lambda d: d.update(model="other"),
        lambda d: d.update(done=False),
        lambda d: d.update(done_reason="length"),
        lambda d: d.update(eval_count=True),
        lambda d: d.update(eval_count=129),
        lambda d: d.update(message=[]),
        lambda d: d["message"].update(
            content='{"answer":"x","answer":"y","sourceIds":["S1"]}'
        ),
        lambda d: d["message"].update(
            content='{"answer":"x","sourceIds":["S1"],"url":"evil"}'
        ),
        lambda d: d["message"].update(content="not JSON"),
        lambda d: d["message"].update(
            content='{"answer":"x","sourceIds":["S1"],"extra":NaN}'
        ),
        lambda d: d["message"].update(tool_calls=[{"name": "shell"}]),
        lambda d: d["message"].update(thinking="private trace"),
    ],
)
def test_malformed_output_is_rejected_without_repair(monkeypatch, mutation):
    data = response()
    mutation(data)
    calls = []
    transport(
        monkeypatch, lambda r: (calls.append(r), httpx.Response(200, json=data))[1]
    )
    with pytest.raises(ExecutionFailure, match="INVALID_MODEL_OUTPUT"):
        asyncio.run(OllamaProvider().complete(MESSAGES))
    assert len(calls) == 1


@pytest.mark.parametrize("status", [301, 302, 404, 500, 503, 504])
def test_fail_closed_no_redirect_or_retry(monkeypatch, status):
    calls = []
    transport(
        monkeypatch,
        lambda r: (
            calls.append(r),
            httpx.Response(status, headers={"Location": "http://untrusted"}),
        )[1],
    )
    with pytest.raises(ExecutionFailure) as error:
        asyncio.run(OllamaProvider().complete(MESSAGES))
    if status == 504:
        assert error.value.code == "PROVIDER_TIMEOUT"
    assert len(calls) == 1


def test_bounded_body_missing_usage_and_context_preflight(monkeypatch):
    transport(monkeypatch, lambda r: httpx.Response(200, content=b"x" * 65537))
    with pytest.raises(ExecutionFailure, match="INVALID_MODEL_OUTPUT"):
        asyncio.run(OllamaProvider().complete(MESSAGES))
    with pytest.raises(ExecutionFailure, match="CONTEXT_LIMIT"):
        asyncio.run(
            OllamaProvider().complete([{"role": "user", "content": "x" * 6001}])
        )
    data = response()
    del data["eval_count"]
    del data["prompt_eval_count"]
    transport(monkeypatch, lambda r: httpx.Response(200, json=data))
    result = asyncio.run(OllamaProvider().complete(MESSAGES))
    assert result.usage.inputTokens is None and result.usage.outputTokens is None


@pytest.mark.parametrize(
    "raw", [b"[]", b'{"model":NaN}', b"[" * 2000 + b"0" + b"]" * 2000]
)
def test_nonobject_nonfinite_and_deep_json_fail_safely(monkeypatch, raw):
    transport(monkeypatch, lambda r: httpx.Response(200, content=raw))
    with pytest.raises(ExecutionFailure, match="INVALID_MODEL_OUTPUT"):
        asyncio.run(OllamaProvider().complete(MESSAGES))


def test_unknown_citation_still_rejected_by_shared_graph(monkeypatch):
    from test_execution import request_model

    from agent_runtime.execution.graph import build_graph

    data = response()
    data["message"]["content"] = json.dumps(
        {"answer": "invented", "sourceIds": ["S999"]}
    )
    transport(monkeypatch, lambda r: httpx.Response(200, json=data))
    with pytest.raises(ExecutionFailure, match="INVALID_MODEL_OUTPUT"):
        asyncio.run(build_graph(OllamaProvider()).ainvoke({"request": request_model()}))


def test_timeout_and_missing_model_do_not_dispatch_twice(monkeypatch):
    def timeout(request):
        raise httpx.ReadTimeout("private details")

    transport(monkeypatch, timeout)
    with pytest.raises(ExecutionFailure, match="PROVIDER_TIMEOUT"):
        asyncio.run(OllamaProvider().complete(MESSAGES))
    monkeypatch.setenv("OLLAMA_MODEL", "arbitrary")
    with pytest.raises(ExecutionFailure, match="MODEL_UNAVAILABLE"):
        asyncio.run(OllamaProvider().complete(MESSAGES))


def test_native_proposal_is_inert_and_same_schema(monkeypatch):
    data = response()
    data["message"]["content"] = json.dumps(
        {
            "toolName": "admissions.create_followup_task",
            "arguments": {
                "title": "Review application",
                "description": "Review documents only.",
                "priority": "NORMAL",
            },
            "rationale": "Independent manager review required.",
        }
    )
    transport(monkeypatch, lambda r: httpx.Response(200, json=data))
    result = asyncio.run(OllamaProvider().propose(MESSAGES))
    assert result.result.toolName == "admissions.create_followup_task"
    assert set(result.result.model_dump()) == {"toolName", "arguments", "rationale"}


@pytest.mark.parametrize("timeout", [False, True])
def test_relay_actual_unix_transport_denies_other_routes_and_capacity(
    monkeypatch, tmp_path, timeout
):
    from agent_runtime.execution import relay

    async def scenario():
        calls = []
        entered, release = asyncio.Event(), asyncio.Event()

        async def upstream(raw):
            calls.append(raw)
            entered.set()
            await release.wait()
            if timeout:
                raise httpx.ReadTimeout("Private upstream detail")
            return json.dumps(response()).encode()

        monkeypatch.setattr(relay, "upstream", upstream)
        socket = str(tmp_path / "relay.sock")
        server = await asyncio.start_unix_server(
            relay.Relay().handle, path=socket, limit=8192
        )
        async with server:
            async with ORIGINAL_CLIENT(
                transport=httpx.AsyncHTTPTransport(uds=socket), trust_env=False
            ) as client:
                denied = await client.post(
                    "http://ollama/api/pull", json={"model": "evil"}
                )
                assert denied.status_code == 400
                bad = await client.post(
                    "http://ollama/api/chat", json={"model": "arbitrary"}
                )
                assert bad.status_code == 400 and not calls
                deep = await client.post(
                    "http://ollama/api/chat", content=b"[" * 2000 + b"0" + b"]" * 2000
                )
                assert deep.status_code == 400 and not calls
                body = {
                    "model": "qwen3:8b",
                    "messages": [{"role": "user", "content": "S1: Synthetic"}],
                    "format": {},
                    "stream": False,
                    "think": False,
                    "keep_alive": "2m",
                    "options": {
                        "num_ctx": 8192,
                        "num_thread": 4,
                        "num_gpu": 0,
                        "temperature": 0,
                        "seed": 16,
                        "num_predict": 128,
                    },
                }
                first = asyncio.create_task(
                    client.post("http://ollama/api/chat", json=body)
                )
                await entered.wait()
                busy = await client.post("http://ollama/api/chat", json=body)
                assert busy.status_code == 503 and len(calls) == 1
                release.set()
                assert (await first).status_code == (504 if timeout else 200)

    asyncio.run(scenario())


def test_relay_checks_reviewed_digest_before_chat(monkeypatch):
    from agent_runtime.execution import relay

    calls = []

    def handler(request):
        calls.append(str(request.url))
        return httpx.Response(
            200, json={"models": [{"name": "qwen3:8b", "digest": "changed"}]}
        )

    def client(**kwargs):
        assert kwargs["trust_env"] is False and kwargs["follow_redirects"] is False
        return ORIGINAL_CLIENT(transport=httpx.MockTransport(handler))

    monkeypatch.setattr(httpx, "AsyncClient", client)
    with pytest.raises(ValueError, match="Reviewed local model unavailable"):
        asyncio.run(relay.upstream(b"{}"))
    assert calls == ["http://127.0.0.1:11434/api/tags"]


def test_relay_records_actual_timings_without_content(monkeypatch, capsys):
    from agent_runtime.execution import relay
    from agent_runtime.execution.ollama import LOCAL_DIGEST

    calls = []
    data = response()
    data.update(
        eval_duration=2000000000,
        load_duration=1234,
        prompt_eval_duration="private_metadata",
    )
    data["message"]["content"] = "private_generated_content"

    def handler(request):
        calls.append(request.url.path)
        if request.url.path == "/api/tags":
            return httpx.Response(
                200, json={"models": [{"name": "qwen3:8b", "digest": LOCAL_DIGEST}]}
            )
        return httpx.Response(200, json=data)

    def client(**kwargs):
        assert kwargs["trust_env"] is False and kwargs["follow_redirects"] is False
        return ORIGINAL_CLIENT(transport=httpx.MockTransport(handler))

    monkeypatch.setattr(httpx, "AsyncClient", client)
    asyncio.run(relay.upstream(b"{}"))
    output = capsys.readouterr().out
    assert "private_" not in output
    dispatch, result = [json.loads(line) for line in output.splitlines()]
    assert calls == ["/api/tags", "/api/chat"]
    assert dispatch["event"] == "ollama_dispatch"
    assert dispatch["callId"] == result["callId"]
    assert result["eval_count"] == 20 and result["eval_duration"] == 2000000000
    assert result["load_duration"] == 1234
    assert "prompt_eval_duration" not in result
