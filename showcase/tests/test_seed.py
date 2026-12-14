"""Offline safety checks; actual API idempotency is exercised by seed reruns."""

import json
from pathlib import Path

import httpx
import pytest

from showcase.seed import Api, guard, stable, write_private


@pytest.mark.parametrize(
    "url,enabled",
    [
        ("http://127.0.0.1:8080", False),
        ("https://example.com", True),
        ("http://127.0.0.1:8080/path", True),
        ("http://:secret@127.0.0.1:8080", True),
        ("http://127.0.0.1:8080?token=secret", True),
        ("http://127.0.0.1:9999", True),
    ],
)
def test_seed_refuses_implicit_or_nonlocal_targets(url, enabled):
    with pytest.raises(ValueError):
        guard(url, "v1", enabled)


def test_local_opt_in_and_instance_boundaries():
    guard("http://127.0.0.1:8080", "v1", True)
    with pytest.raises(ValueError):
        guard("http://127.0.0.1:8080", "../escape", True)
    assert stable("v1", "pending") == stable("v1", "pending")
    assert stable("v1", "pending") != stable("v2", "pending")


def test_credentials_are_private_and_symlinks_are_rejected(tmp_path: Path):
    target = tmp_path / "credentials.json"
    write_private(target, {"password": "synthetic-test-value"})
    assert target.stat().st_mode & 0o777 == 0o600
    assert json.loads(target.read_text())["password"] == "synthetic-test-value"
    link = tmp_path / "link.json"
    link.symlink_to(target)
    with pytest.raises(ValueError):
        write_private(link, {})
    assert "password" in json.loads(target.read_text())


def test_api_does_not_expose_error_body_or_follow_redirects():
    api = Api("http://127.0.0.1:8080")
    api.client.close()
    api.client = httpx.Client(
        base_url="http://127.0.0.1:8080",
        transport=httpx.MockTransport(
            lambda _: httpx.Response(
                302, headers={"Location": "https://example.com"}, text="private-token"
            )
        ),
        follow_redirects=False,
    )
    with pytest.raises(RuntimeError) as error:
        api.call("GET", "/example")
    assert "302" in str(error.value)
    assert "private-token" not in str(error.value)
    api.client.close()
