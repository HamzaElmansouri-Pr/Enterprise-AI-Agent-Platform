import json
from pathlib import Path

import pytest
from pydantic import ValidationError

from agent_runtime.tools.selection import selection

FIXTURE = (
    Path(__file__).resolve().parents[3]
    / "evaluation/datasets/tool-demo-v1/selections.json"
)


def test_shared_java_python_offline_selections_are_typed_and_redacted():
    proposals = json.loads(FIXTURE.read_text())
    parsed = [selection.validate_json(json.dumps(p)) for p in proposals]
    assert [p.toolId for p in parsed] == [
        "knowledge.search",
        "utility.calculate",
        "admissions.create_followup_task",
    ]
    assert parsed[1].arguments.left == "250"
    assert parsed[1].arguments.right == "3"
    assert "250" not in repr(parsed[1])
    assert "registration" not in repr(parsed[0])


@pytest.mark.parametrize(
    "mutation",
    [
        {"toolId": "shell.execute"},
        {"toolVersion": 2},
        {"toolVersion": True},
        {"tenantId": "forged"},
        {"approvalRequired": False},
        {"status": "APPROVED"},
        {"arguments": {"operation": "EVAL", "left": "1", "right": "2"}},
        {"arguments": {"operation": "ADD", "left": 1, "right": "2"}},
        {"arguments": {"operation": "ADD", "left": "NaN", "right": "2"}},
    ],
)
def test_untrusted_authority_unknown_tools_versions_and_schema_are_rejected(mutation):
    proposal = json.loads(FIXTURE.read_text())[1]
    with pytest.raises(ValidationError):
        selection.validate_json(json.dumps({**proposal, **mutation}))
