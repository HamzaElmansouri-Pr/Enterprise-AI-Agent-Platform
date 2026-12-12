# EAAP-018 — Three typed tools, one deterministic demo

Implemented under the approved portfolio scope; pending independent review.
Base: EAAP-017 `de1dc57890340b9f2989f10c6b7928031599a48a`, unmerged PR #20.
The portfolio instructions are persisted in `AGENTS.md` for subsequent milestones.

## Capability and actual demo

Three fixed typed registrations reuse the existing application services:

| Tool | Input → output | Safety |
| --- | --- | --- |
| `knowledge.search` | Query → up to 3 original passages | Existing lexical retrieval, current membership, DRAFT agent, associations and FORCE RLS |
| `utility.calculate` | Decimal fee × 1–100 applicants → exact decimal total | Multiplication only; no expression evaluator, shell or network |
| `admissions.create_followup_task` | Derived proposal → pending approval or existing approved action | Existing gateway, different-manager approval, digest binding and idempotent execution |

**Observed result:** synthetic `registration.txt` was retrieved; user-entered
250 MAD × 3 applicants produced **750 MAD**. Preparation returned
`PENDING_APPROVAL` with zero tasks. Execution before approval was denied. A separate
test manager approved through the existing API; resumed execution returned
`SUCCEEDED` and one persisted follow-up. Replay returned the same task, still one.
The follow-up includes the calculated total and original document/chunk UUIDs.
[Actual synthetic trace](evidence/eaap-018/demo.json) records both stages.

**Simulation:** the plan is fixed application code; ingestion embeddings use a
clearly labeled deterministic test fixture. No LLM is invoked. **Real operations:**
HTTP authorization, PostgreSQL lexical retrieval/RLS, exact decimal arithmetic,
existing approval validation and task persistence. Fee/count are explicit user
inputs; retrieval does not automatically extract or verify the amount.

## Reproduce offline

Use the existing local Java/Maven cache and Docker; no paid keys or model assets:

```sh
export TOOLS=/home/hamza/.local/state/eaap-015
export JAVA_HOME="$TOOLS/jdk"
export MAVEN_USER_HOME="$TOOLS/maven"
export PATH="$TOOLS/tools:$PATH"
cd services/control-plane
./mvnw -o -B -ntp -Dmaven.repo.local="$TOOLS/m2" \
  -Dtest=CalculationTest \
  '-Dit.test=ToolDemoIT,ToolGatewayIT#onlyManagersSubmitManualAndSelfApprovalNeverSucceeds+manualSubmissionAndApprovalHaveNoEffectAndExecuteCreatesOneRealTask' \
  -Ddemo.report=/tmp/eaap-018-demo.json verify
cd ../..
npm --prefix apps/web test -- --run src/tests/tool-demo.test.tsx src/tests/provider-settings.test.tsx
npm --prefix apps/web run build
npm --prefix apps/web run lint
python3 -m deploy.scripts.check
git diff --check
```

The demonstration uses disposable PostgreSQL Testcontainers. It does not touch the
developer database. First-time dependency setup requires ordinary dependency/image
registries; the offline Maven command assumes the established cache.

In the existing console, an OWNER/ADMIN selects **Three-tool demo**, an agent with
READY associated registration knowledge, and the default 250/3 inputs. Click
**Prepare follow-up**. A different manager approves the displayed proposal in
**Tool proposals**. Return with the same agent, inputs and proposal UUID, then
click **Run approved follow-up**. The screen shows the three statuses/timings,
source IDs, total, proposal and task. Existing ingestion setup is unchanged.

API: `POST /api/v1/tenants/{tenantId}/agents/{agentId}/tool-demo` with
`{query,unitFee:"250",applicants:3,approvedProposalId?:UUID}`. Initial calls create
only a proposal; resumed calls execute only the matching approved proposal.
Changed amount/source/agent is rejected. Unknown fields and malformed types fail.
Responses include `planning:"DETERMINISTIC_NO_LLM"`, trace ID, three steps,
passages, total, proposal/task IDs and actual status. No automatic retries.

## Focused checks and review notes

- **Passed:** 2 decimal unit tests, 3 end-to-end/security demo tests, 2 existing
  gateway approval/idempotency regressions, 6 web tests (2 demo + 4 Settings),
  TypeScript/production build, ESLint, source/secret gate and whitespace review.
- **Security:** positive/negative tenant, agent, membership, manager, self-approval,
  unapproved execution, changed approved inputs, malformed/oversized requests,
  hostile text rendering and replay checks. Existing RLS and approvals are reused.
- **Resources:** fixed three-step plan, 4 KiB request bound, query ≤1000 code points,
  at most 3 passages, bounded decimal fee (9 integer/2 fractional digits), applicant
  count 1–100; existing retrieval/SQL deadlines. No added concurrency, retry or cache.
- **Architecture/files:** `Calculation` is pure domain arithmetic;
  `TypedToolRegistry` and `ToolDemo` are application composition over existing
  knowledge/gateway services; controller/security/wiring expose one narrow route.
  Web contracts/client, `ToolDemo.tsx` and one navigation entry provide minimal UI.
  `ToolDemoIT`, `CalculationTest` and web demo tests cover behavior. No schema,
  dependency, Python runtime or existing answer-graph changes.
- **Failures repaired:** initial demo mapped knowledge errors to generic 500;
  the final route preserves safe existing 404/409 errors. Initial web wiring/fixture
  type and label-selector errors were corrected; final checks passed unchanged
  security assertions.
- **Skipped:** GUI automation, paid/live model calls, full unrelated suites,
  deployment rehearsals and retrieval benchmarking. No Python change needs tests.
- **Limits/deviations:** multiplication only; lexical search requires existing
  READY knowledge; trace is transient in the response/view; proposals/tasks retain
  their existing persistence. Exact reviewed payload must still match on resume.
  No free-form planning, plugin marketplace, new approvals or future milestone work.
  No deviations from the approved MVP scope.
- **Git/review:** `feat/eaap-018-typed-tools`, stacked on
  `feat/eaap-017-advanced-rag` at the configured GitHub origin. Commit/push and
  unmerged PR evidence are reported in the delivery response. No automatic merge;
  review the small registry, payload binding and simulated/real distinction.
