"""Version-one selection wire contract; no tokens, roles, tenants or approval decisions.

An agent proposes one of three fixed shapes. Only Spring may validate/execute it.
No model invocation or automatic tool discovery/registration is performed here.
"""

from typing import Annotated, Literal
from uuid import UUID

from pydantic import Field, TypeAdapter, field_validator

from agent_runtime.execution.contracts import PrivateModel
from agent_runtime.proposals.contracts import ToolProposal


class SearchArguments(PrivateModel):
    query: Annotated[str, Field(min_length=1, max_length=1000)]

    @field_validator("query")
    @classmethod
    def valid_query(cls, value):
        if not value.strip() or "\0" in value:
            raise ValueError("invalid query")
        value.encode("utf-8", errors="strict")
        return value


DecimalOperand = Annotated[str, Field(pattern=r"^-?[0-9]{1,9}(\.[0-9]{1,6})?$")]


class ArithmeticArguments(PrivateModel):
    operation: Literal["ADD", "SUBTRACT", "MULTIPLY", "DIVIDE"]
    left: DecimalOperand
    right: DecimalOperand


class ActionArguments(PrivateModel):
    payload: ToolProposal
    approvedProposalId: UUID | None = None


class VersionedSelection(PrivateModel):
    toolVersion: Literal[1]
    requestId: UUID

    @field_validator("toolVersion", mode="before")
    @classmethod
    def strict_version(cls, value):
        if type(value) is not int:
            raise ValueError("tool version must be an integer")
        return value


class SearchSelection(VersionedSelection):
    toolId: Literal["knowledge.search"]
    arguments: SearchArguments


class ArithmeticSelection(VersionedSelection):
    toolId: Literal["utility.calculate"]
    arguments: ArithmeticArguments


class ActionSelection(VersionedSelection):
    toolId: Literal["admissions.create_followup_task"]
    arguments: ActionArguments


selection = TypeAdapter(
    Annotated[
        SearchSelection | ArithmeticSelection | ActionSelection,
        Field(discriminator="toolId"),
    ]
)
