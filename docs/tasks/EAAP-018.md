# EAAP-018 — Agent tool calling MVP

Portfolio scope; pending independent review. Branch `feat/eaap-018-tool-calling-mvp`.
PRs #19 (EAAP-016) and #20 (EAAP-017) were checked on 2026-12-13: both open,
unmerged. This branch stacks on EAAP-017 (`de1dc57890340b9f2989f10c6b7928031599a48a`).
It supersedes the earlier MVP in #21 without modifying or merging that PR.
Existing Node 22 and signing-key cleanup fixes are preserved.

## Architecture and tools

The agent-scoped workflow selects three fixed, typed handlers through Spring's
existing authorization and execution boundary. Selection is **simulated application
code**, not autonomous LLM reasoning. Python has matching strict selection contracts;
the existing grounded-answer LangGraph remains unchanged. All effects use Spring.

| Tool | Arguments → result | Existing boundary |
| --- | --- | --- |
| `knowledge.search` | Query → at most 3 passages with document/chunk IDs | Dense retrieval, associated READY knowledge, membership and FORCE RLS |
| `utility.calculate` | ADD/SUBTRACT/MULTIPLY/DIVIDE, decimal strings → decimal string | Bounded arithmetic; no expressions or code execution |
| `admissions.create_followup_task` | Validated payload, optional proposal ID → proposal/status/task ID | Existing independent manager approval, digest and transactional replay protection |

```mermaid
flowchart LR
    Request[User request] --> Search[Dense knowledge.search]
    Search --> Values[Validate synthetic numeric fields]
    Values --> Calculate[utility.calculate]
    Calculate --> Proposal[Existing follow-up proposal]
    Proposal --> Approval[Different manager approves]
    Approval --> Execute[Existing gateway executes once]
    Execute --> Trace[Result and simple trace]
```

`GET /api/v1/tenants/{t}/agents/{a}/tools` discovers permitted registrations.
`POST .../tools/calls` accepts `{toolId,toolVersion:1,requestId,arguments}`.
Authority comes from JWT and current membership, never selected arguments. Only
version 1 exists; there is no dynamic registration or version negotiation.
`POST .../tool-demo` accepts `{query,requestId,approvedProposalId?}` and returns the
three calls, arguments, statuses, timings, citations, total and proposal/task IDs.
Legacy fee/count fields remain accepted only when they match retrieved values.
Reuse `requestId` on retry; a new workflow needs a new UUID.

## One offline demonstration

Request: **“Search the admission requirements, calculate the total registration
cost, and create a follow-up task.”**

Associate a synthetic `registration.txt` with a DRAFT agent, using existing ingestion:

```text
Admission requirements: passport and transcript.
Registration fee (MAD): 250
Applicant count: 3
```

In **Ask an agent → Show simulated tool workflow** (also **Three-tool demo**), select
that agent and prepare the follow-up. Fee/count are parsed from exact numeric labels,
not supplied by the UI. Missing, duplicate or malformed values fail closed. Retrieved
prose cannot name tools, supply action instructions or bypass approval. Only validated
numbers and original source UUIDs enter the fixed action template.

A different manager approves in **Tool proposals**. Return with the same agent,
query and proposal ID, then run the approved follow-up. Replay returns the same task.
Changing the source-derived payload requires a new proposal and approval.

The automated demo uses mocked embedding vectors with **real** PostgreSQL dense
retrieval/RLS, arithmetic, approval API and task persistence. Expected result:
**250 × 3 = 750 MAD; zero tasks before approval; exactly one after approval and replay**.
Actual synthetic output: [demo.json](evidence/eaap-018/demo.json).
No paid API, model download or browser automation is required.

## Focused validation

Run from the repository root, using the existing cached tools and Docker:

```sh
export TOOLS=/home/hamza/.local/state/eaap-015
export JAVA_HOME="$TOOLS/jdk" MAVEN_USER_HOME="$TOOLS/maven"
export PATH="$TOOLS/tools:$PATH"
(cd services/control-plane && ./mvnw -o -B -ntp -Dmaven.repo.local="$TOOLS/m2" \
  -Dtest=CalculationTest,SecureToolUnitTest -Dit.test=ToolDemoIT,ToolGatewayIT \
  -Ddemo.report=/tmp/eaap-018-mvp-demo.json verify)
services/agent-runtime/.venv/bin/python -m pytest services/agent-runtime/tests/test_tool_selection.py -q
services/agent-runtime/.venv/bin/ruff check services/agent-runtime/agent_runtime/tools services/agent-runtime/tests/test_tool_selection.py
services/agent-runtime/.venv/bin/ruff format --check services/agent-runtime/agent_runtime/tools services/agent-runtime/tests/test_tool_selection.py
npm --prefix apps/web test -- --run src/tests/tool-demo.test.tsx src/tests/provider-settings.test.tsx
npm --prefix apps/web test -- --run src/tests/features.test.tsx -t 'single-turn execution|retrieving an existing run'
npm --prefix apps/web run build
npm --prefix apps/web run lint
python3 -m deploy.scripts.check
git diff --check
```

**Passed on 2026-12-13:** 7 Java unit tests, 29 Java integration tests (6 demo +
23 existing gateway), 10 Python contract tests, 13 distinct React tests (demo, execution and Settings), frontend typecheck/
production build and lint, Ruff check/format, source/secret gate and whitespace review.
The deterministic end-to-end demo completed with one persisted task after replay.

Java integration tests use disposable PostgreSQL containers, not the developer DB.
The offline Maven command assumes dependencies/images were previously cached.

## Review report

- **Files/boundaries:** pure `Arithmetic` and `RegistrationEstimate` domain values;
  application `TypedToolRegistry`, `ToolCalls`, `ToolDemo` compose existing knowledge
  and gateway services. `ToolCallsController`, narrow security routes and wiring
  expose transport. `ProposalStore`/`JdbcProposalStore` add idempotent preparation
  using the existing proposal UUID, without schema changes. Python `tools/selection`
  and shared fixtures define the same strict wire shapes. Web API contracts/client,
  `ToolDemo`, `Executions` and focused component tests provide the minimal view.
- **Security:** existing membership, agent status, tenant/creator isolation, FORCE
  RLS, separate approval, immutable digest and transactional effect controls remain.
  Tests cover successful calls, malformed/forged arguments, unknown tool/version,
  cross-tenant/agent and revoked access, self/unapproved execution, changed payload,
  duplicate preparation and execution, hostile text rendering and log redaction.
- **Performance:** three fixed calls/run; four active handlers/process; no queues,
  retries or new caches. Requests bounded to 4 KiB/demo or 8 KiB/call; at most three
  bounded passages; 16 KiB result/32 KiB call envelope. Existing dense embedding
  HTTP and SQL deadlines remain; elapsed checks are cooperative, not preemptive.
  An already committed action is never relabeled as a timeout. Trace records latency.
- **Compatibility:** existing proposal/action APIs, answer graph and source identity
  remain. Demo search intentionally switches from lexical to dense; default test
  embeddings are simulated. No dependency upgrades, migrations or new approval system.
- **Limitations/deviations:** fixed simulated plan and exact synthetic numeric format;
  not general document extraction. Live LLM selection/quality, browser UX acceptance,
  full unrelated suites and deployment are unverified. Trace is response/view only;
  proposals/tasks retain normal persistence. No future milestone work.
- **Review:** inspect trusted context derivation, source-to-action validation and
  replay behavior. Human architect acceptance remains pending. Commit, push and
  unmerged PR evidence are supplied in the delivery response.
