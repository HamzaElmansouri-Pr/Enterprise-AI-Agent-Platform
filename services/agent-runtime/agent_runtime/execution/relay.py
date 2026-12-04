"""Operator-run host relay. Unix clients may only request bounded local chat."""

import argparse
import asyncio
import json
import os
import time
import uuid
from pathlib import Path

import httpx

from agent_runtime.execution.ollama import LOCAL_DIGEST, LOCAL_MODEL, strict_json


def validate(payload):
    if set(payload) != {
        "model",
        "messages",
        "format",
        "stream",
        "think",
        "keep_alive",
        "options",
    }:
        raise ValueError("Unexpected fields")
    if (
        payload["model"] != LOCAL_MODEL
        or payload["stream"] is not False
        or payload["think"] is not False
        or payload["keep_alive"] != "2m"
    ):
        raise ValueError("Unexpected model or mode")
    options = payload["options"]
    expected = {
        "num_ctx": 8192,
        "num_thread": 4,
        "num_gpu": 0,
        "temperature": 0,
        "seed": 16,
    }
    if (
        set(options) != set(expected) | {"num_predict"}
        or any(options[k] != v for k, v in expected.items())
        or type(options["num_predict"]) is not int
        or not 1 <= options["num_predict"] <= 256
    ):
        raise ValueError("Unsafe options")
    if (
        not isinstance(payload["format"], dict)
        or not isinstance(payload["messages"], list)
        or not 1 <= len(payload["messages"]) <= 3
    ):
        raise ValueError("Invalid schema or messages")
    for message in payload["messages"]:
        if (
            set(message) != {"role", "content"}
            or message["role"] not in {"system", "user"}
            or not isinstance(message["content"], str)
        ):
            raise ValueError("Invalid message")
    if (
        len(json.dumps(payload["messages"], ensure_ascii=False).encode())
        + len(json.dumps(payload["format"]).encode())
        > 6000
    ):
        raise ValueError("Context too large")


async def upstream(raw):
    # Fixed loopback destination, no redirects, environment proxies or retries.
    async with httpx.AsyncClient(
        trust_env=False, follow_redirects=False, timeout=39
    ) as client:
        async with client.stream("GET", "http://127.0.0.1:11434/api/tags") as tags:
            inventory = bytearray()
            async for chunk in tags.aiter_bytes():
                inventory.extend(chunk)
                if len(inventory) > 65536:
                    raise ValueError("Oversized model inventory")
            models = strict_json(inventory)["models"]
            if tags.status_code != 200 or not any(
                isinstance(model, dict)
                and model.get("name") == LOCAL_MODEL
                and model.get("digest") == LOCAL_DIGEST
                for model in models
            ):
                raise ValueError("Reviewed local model unavailable")
        call_id = uuid.uuid4().hex
        print(
            json.dumps(
                {
                    "event": "ollama_dispatch",
                    "callId": call_id,
                    "model": LOCAL_MODEL,
                    "requestBytes": len(raw),
                }
            ),
            flush=True,
        )
        started = time.monotonic()
        async with client.stream(
            "POST",
            "http://127.0.0.1:11434/api/chat",
            content=raw,
            headers={"Content-Type": "application/json"},
        ) as response:
            if response.status_code != 200:
                raise ValueError("Unavailable upstream")
            body = bytearray()
            async for chunk in response.aiter_bytes():
                body.extend(chunk)
                if len(body) > 65536:
                    raise ValueError("Oversized upstream")
            # Operator-only measurements, without messages, generated content,
            # credentials or arbitrary provider strings. The adapter still owns
            # strict completion/schema validation; telemetry grants no authority.
            record = {
                "event": "ollama_result",
                "callId": call_id,
                "model": LOCAL_MODEL,
                "wallSeconds": time.monotonic() - started,
            }
            try:
                data = strict_json(body)
                for key in (
                    "load_duration",
                    "prompt_eval_count",
                    "prompt_eval_duration",
                    "eval_count",
                    "eval_duration",
                    "total_duration",
                ):
                    value = data.get(key)
                    if type(value) is int and 0 <= value <= 10**12:
                        record[key] = value
            except (
                ValueError,
                TypeError,
                AttributeError,
                RecursionError,
                UnicodeError,
            ):
                pass
            print(json.dumps(record), flush=True)
            return bytes(body)


class Relay:
    def __init__(self):
        self.active = asyncio.Lock()

    async def handle(self, reader, writer):
        status, body = 503, b'{"detail":"local_model_unavailable"}'
        acquired = False
        try:
            if self.active.locked():
                return
            await self.active.acquire()
            acquired = True
            async with asyncio.timeout(3):
                header = await reader.readuntil(b"\r\n\r\n")
                lines = header.decode("ascii").split("\r\n")
                if lines[0] != "POST /api/chat HTTP/1.1":
                    raise ValueError("Forbidden route")
                headers = {}
                for line in lines[1:]:
                    if not line:
                        continue
                    name, value = line.split(":", 1)
                    name = name.lower()
                    if name in headers:
                        raise ValueError("Duplicate header")
                    headers[name] = value.strip()
                size = int(headers.get("content-length", "0"))
                if "transfer-encoding" in headers or not 1 <= size <= 128 * 1024:
                    raise ValueError("Invalid body framing")
                raw = await reader.readexactly(size)
                validate(strict_json(raw))
            async with asyncio.timeout(40):
                try:
                    body = await upstream(raw)
                except (ValueError, KeyError, TypeError, RecursionError):
                    raise OSError("Local inference unavailable") from None
            status = 200
        except (
            ValueError,
            TypeError,
            KeyError,
            UnicodeError,
            asyncio.IncompleteReadError,
            asyncio.LimitOverrunError,
            RecursionError,
        ):
            status, body = 400, b'{"detail":"invalid_local_request"}'
        except (TimeoutError, httpx.TimeoutException):
            status, body = 504, b'{"detail":"local_model_timeout"}'
        except (OSError, httpx.HTTPError):
            pass
        finally:
            # Keep the slot until the fixed upstream timeout, even if a client
            # disconnected; no hidden retry or second concurrent model request.
            if acquired:
                self.active.release()
            try:
                writer.write(
                    (
                        f"HTTP/1.1 {status} Result\r\n"
                        "Content-Type: application/json\r\n"
                        f"Content-Length: {len(body)}\r\n"
                        "Connection: close\r\n\r\n"
                    ).encode()
                    + body
                )
                async with asyncio.timeout(2):
                    await writer.drain()
            except (OSError, TimeoutError):
                pass
            writer.close()
            try:
                async with asyncio.timeout(2):
                    await writer.wait_closed()
            except (OSError, TimeoutError):
                pass


async def serve(directory):
    directory = Path(directory).resolve(strict=True)
    if directory.stat().st_uid != os.getuid() or directory.stat().st_mode & 0o007:
        raise ValueError("Relay directory must be owned and inaccessible to others")
    socket = directory / "ollama.sock"
    if socket.exists():
        raise ValueError("Socket already exists; stop/review previous relay first")
    server = await asyncio.start_unix_server(
        Relay().handle, path=str(socket), limit=8192, backlog=8
    )
    try:
        os.chown(socket, -1, directory.stat().st_gid)
        socket.chmod(0o660)
        async with server:
            await server.serve_forever()
    finally:
        socket.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", required=True)
    args = parser.parse_args()
    asyncio.run(serve(args.directory))


if __name__ == "__main__":
    main()
