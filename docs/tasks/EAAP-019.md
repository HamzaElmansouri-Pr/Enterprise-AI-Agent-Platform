# EAAP-019 — Multi-agent orchestration MVP

Offline portfolio MVP; pending independent review. Branch
`feat/eaap-019-multi-agent-mvp` starts at EAAP-018 `fc0b20c` (PR #23).
PRs #19, #20 and #23 were checked on 2026-12-13: open and unmerged.
The new PR stacks on #23; no previous PR is modified or merged.

## Architecture and roles

Exactly three specialists execute in a **real LangGraph StateGraph**. Their
responses are deterministic simulation, not model-driven collaboration.

```mermaid
flowchart LR
    UI[Multi-Agent Demo] --> Spring[JWT and agent authorization]
    Spring --> Search[Researcher adapter: existing knowledge.search]
    Search --> Researcher[LangGraph Researcher: evidence collection]
    Researcher --> Analyst[Analyst: findings and uncertainty]
    Analyst --> Reviewer[Reviewer: citation references]
    Reviewer -->|PASS| Complete[END: cited answer]
    Reviewer -->|NEEDS_REVISION, count 0| Analyst
    Reviewer -->|NEEDS_REVISION, count 1| Incomplete[END: INCOMPLETE]
```

- **Researcher:** Spring performs the existing typed dense `knowledge.search`
  using the live JWT actor, tenant and DRAFT agent. `GroundedAnswer.prepare` maps
  passages to S1–S3 while retaining original document/chunk citations. The Python
  Researcher node consumes this authorized tool-result snapshot and produces a
  structured evidence collection. Python receives no user credentials or retrieval
  authority. This split follows the existing Spring-first RAG execution boundary.
- **Analyst:** receives the original question, Researcher findings and review
  feedback through shared state. Deterministically extracts the synthetic dataset's
  three labeled fields into cited findings; reports uncertainty separately.
- **Reviewer:** checks each finding has source IDs present in authorized evidence.
  Unknown/missing citations trigger a single Analyst revision. A second failure
  returns `complete:false`, `NEEDS_REVISION`, an `INCOMPLETE` answer and no final
  sources. A citation-membership PASS **does not prove factual correctness**.

Typed shared state explicitly contains `request_id`, `original_question`,
`authorized_evidence`, `research_findings`, `analyst_draft`, `reviewer_feedback`,
`final_answer`, `current_step`, `revision_count`, `execution_trace`, `complete`
and `source_ids`. Conditional edges permit three normal nodes or five nodes with
revision; recursion limit is six. No business actions exist in this graph.

## Modes and API

**DETERMINISTIC:** available through the console and API, always labeled simulation.
It actually runs LangGraph, including conditional routing. **REAL_MODEL:** explicitly
deferred; the internal mode returns 503 without invoking a provider. Existing
providers return a single `Answer`, rather than specialist drafts/feedback;
adding role-specific model contracts, prompts and budgets is outside this MVP.
No second LLM integration layer or credentials are introduced.

`POST /api/v1/tenants/{t}/agents/{a}/multi-agent-demo` accepts only `{question}`.
Clients cannot supply evidence, sources, tenant authority, mode or verdict. Spring
calls `/internal/executions/multi-agent` with the existing dedicated execution
secret. The response includes specialist outputs, final answer, original citation
map, revision count, ordered timeline and elapsed milliseconds. Spring independently
validates final source membership, request identity and trace/revision bounds, then
rechecks current membership/agent access. Results remain in the response/view.

## Run the demo

Use [the synthetic fixture](../../evaluation/datasets/multi-agent-v1/admissions.json).
Upload its `text` as a text document and associate it with a DRAFT agent through
existing ingestion. In **Multi-Agent Demo**, select that agent and run the default
question: “What are the admission requirements and registration costs, and what
should an applicant prepare?”

Observed answer: passport and transcript; **250 MAD per applicant**; original
documents and completed application. Researcher → Analyst → Reviewer/PASS; S1 maps
to the actual retrieved document/chunk. No proposals or tasks are created.

One-command automated demo starts a temporary Python server, uses disposable
PostgreSQL Testcontainers and closes the server afterward. Embeddings and roles
are deterministic; HTTP, PostgreSQL retrieval/RLS and LangGraph are real:

```sh
export TOOLS=/home/hamza/.local/state/eaap-015
export JAVA_HOME="$TOOLS/jdk" MAVEN_USER_HOME="$TOOLS/maven"
export PATH="$TOOLS/tools:$PATH"
services/agent-runtime/.venv/bin/python evaluation/multi_agent_demo.py \
  --offline --maven-repo "$TOOLS/m2" --report /tmp/eaap-019-demo.json
MULTI_AGENT_REVISION_REPORT=/tmp/eaap-019-revision.json \
  services/agent-runtime/.venv/bin/python -m pytest \
  services/agent-runtime/tests/test_multi_agent.py services/agent-runtime/tests/test_execution.py -q
npm --prefix apps/web test -- --run src/tests/multi-agent.test.tsx src/tests/tool-demo.test.tsx
npm --prefix apps/web run build
npm --prefix apps/web run lint
python3 -m deploy.scripts.check
git diff --check
```

The real-runtime Java integration class runs only when the demo runner supplies
`multi.agent.runtime`; ordinary Java CI does not install the Python virtualenv.
Its three cases were executed through the runner. Transport unit regressions ran
with `./mvnw -o -Dmaven.repo.local="$TOOLS/m2" -Dtest=MultiAgentValidationTest,HttpExecutionRuntimeTest test`
from `services/control-plane`.

Use the project's established cache, virtualenv and Docker. No paid API or browser
is required; first-time dependency/image installation requires registry access.

## Actual traces and focused checks

[Successful HTTP/PG/graph trace](evidence/eaap-019/demo.json):
`Researcher/knowledge.search → Analyst/DETERMINISTIC → Reviewer/PASS`.

[Rejected-citation trace](evidence/eaap-019/revision.json):
`Researcher → Analyst/S99 → Reviewer/NEEDS_REVISION → Analyst/revision 1 → Reviewer/PASS`.
Persistent invalid/missing sources and empty evidence terminate incomplete after
five nodes. The invalid Analyst is injected only in tests, not through a public
fault-control API.

- **Passed:** 12 Java unit tests (2 output-validation plus 10 existing HTTP transport);
  3 Spring/PostgreSQL/real-Python
  integration tests; 44 Python tests (9 multi-agent plus existing execution
  regressions); 6 React tests (3 multi-agent plus 3 existing tool demo); frontend
  typecheck/production build and lint; Ruff check/format; source/secret and diff gates.
- **Security:** positive MEMBER access; unauthenticated, outsider, cross-tenant,
  wrong-agent, archived/revoked access, forged evidence/mode/authority, malformed
  input, unknown/missing sources, private runtime authentication and shared admission
  tests. Hostile retrieved prose cannot trigger actions; React renders it as text.
  Existing FORCE RLS, approvals and replay protections are unchanged.
- **Performance:** existing shared Spring execution admission and Python slots;
  at most one search, three 1200-character passages, five nodes and one revision.
  No retries, queues, caches or migrations. Public body ≤4 KiB; internal request
  ≤16 KiB at Spring, response ≤64 KiB through the existing bounded subscriber.
  Existing embedding/SQL deadlines; graph timeout 10 seconds, HTTP timeout 15 seconds.
  Logs contain IDs/status, not evidence or full graph state; external graph tracing
  is disabled using the existing execution tracing boundary.
- **Files/boundaries:** Python `multi_agent/contracts.py` owns typed state/role
  contracts and `graph.py` owns specialists/routing; existing execution service/API
  supplies secret authentication, admission and transport. Spring application
  `MultiAgentDemo`/`MultiAgentRuntime` compose tools and validate the response;
  existing `HttpExecutionRuntime` implements the port. `MultiAgentController`,
  narrow security route and wiring expose it. Web contracts/client, console entry,
  `MultiAgentDemo.tsx` and component tests provide the view. Demo runner/fixture and
  focused Java/Python tests provide reproduction. No domain depends on transport.
- **Limits/deviations:** exact synthetic labels and fixed simulated specialists;
  question understanding, factual entailment, model collaboration and browser UX
  acceptance remain unverified. Real model mode is deferred as permitted by the
  brief. No distributed orchestration, workflow builder or EAAP-020 work.
- **Review/git:** inspect evidence handoff, independent citation validator and
  bounded revision. Commit/push and unmerged PR evidence are in the delivery report;
  human architectural/security acceptance remains pending.
