# EAAP-020 — Visual Workflow Builder MVP

Portfolio MVP; pending independent review. Branch `feat/eaap-020-visual-workflow-mvp`
starts from `3b90b97304c9706dec859ef961a8145f566fd5c8`, the merge of EAAP-019 PR #24
into `feat/eaap-018-tool-calling-mvp`. On 2026-12-13, #24 and #23 were merged;
EAAP-017 #20 remained open, and master was still at EAAP-015. The new PR targets
the merged dependency branch. No previous PR is modified or merged by this task.

## Architecture and supported schema

React Flow **@xyflow/react 13.1.0**, pinned in the existing package/lock, renders
three draggable specialist nodes and directed edges. Node selection exposes a
simple display label and X/Y position fields; handles connect nodes, while edge
selection/Delete/Backspace or explicit Remove buttons disconnect them. Reset
restores the template. The editor is loaded only when its console page opens.

```mermaid
flowchart LR
    Editor[Visual editor] --> Validator[Bounded JSON validator]
    Validator --> Local[Browser-local layout save/load]
    Validator -->|valid template + question| API[Existing EAAP-019 API]
    API --> Graph[Existing authorized retrieval and LangGraph]
    Graph --> Output[Shared specialist results and timeline]
    Output --> Highlight[Executed nodes highlighted after response]
```

Version 1 JSON fields:

| Field | Supported value |
| --- | --- |
| `schemaVersion` | Exactly `1` |
| `name` | 1–80 characters |
| `nodes` | Exactly one Researcher, Analyst, Reviewer; maximum-five outer bound |
| Node | `{id, role, position:{x,y}, settings:{label}}` |
| IDs | Lowercase letter followed by ≤31 lowercase letters/digits/hyphens; unique |
| Position | Finite X/Y between -5000 and 5000 |
| Label | 1–60 characters, no control characters; display only |
| `edges` | Exactly two `{id,source,target}` connections |

Only **Researcher → Analyst → Reviewer** is valid. Missing/unknown/duplicate nodes,
roles or edges, disconnected nodes, self/reverse/cyclic wiring, editable revision
edges, unknown fields/settings and unsupported versions are rejected. JSON is
bounded to **20 KiB** before parsing; file size is checked before reading. Invalid
imports keep the previous layout. Invalid canvas edits show errors and disable
Run and Save; the submit handler independently revalidates before calling the API.

## Persistence and execution

Save/load uses `localStorage` under a versioned, current-tenant path key. It stores
layout/name/labels only: no question, results, tokens or provider keys. This is
**local-only browser persistence**, not a secure server document store or shared
workflow repository. Save validates first; load validates stored JSON again.
Export provides JSON to copy/save; paste JSON or select a bounded JSON file to import.
Storage failures are reported. Reset changes the canvas, not the saved snapshot.

The builder sends **only `{question}`** through existing `TenantApi.multiAgent`
to the currently authenticated tenant/agent EAAP-019 endpoint. Graph JSON, node
positions, names and display labels never change execution behavior or authority.
The backend remains the fixed three-role deterministic workflow; its one bounded
Reviewer → Analyst revision is internal and cannot be edited. No Spring/Python
production code, persistence service, migration or orchestration engine is added.

The shared `MultiAgentOutput` renders evidence, findings, uncertainty, verdict,
final answer, original citations, duration and ordered timeline. Repeated Analyst/
Reviewer steps display an actual returned revision. The canvas highlights executed
roles **after the completed response**; pending status is a request indicator,
not streaming progress. Failed calls never fabricate results. Editing a layout or
question clears the previous result. Specialists remain deterministic simulations;
no autonomous LLM collaboration is claimed.

## Demonstrate

1. Open **Workflow Builder** with an existing DRAFT agent associated with the
   [synthetic admissions fixture](../../evaluation/datasets/multi-agent-v1/admissions.json).
2. Use the predefined template; drag Researcher or change its X/Y fields. Select
   nodes to edit display labels. Save, leave/reopen the view, then Load saved workflow.
   Positions/labels return; use the canvas Fit View control if needed.
3. Select that agent, keep the admissions question and Run workflow. The existing
   LangGraph returns requirements, **250 MAD per applicant**, preparation guidance,
   original citation IDs and Reviewer PASS. Completed role nodes turn green.
4. Remove Analyst → Reviewer. The disconnected-graph error appears and Run is
   disabled. Reset template restores the executable graph. Connect handles to
   repair edges; unsupported wiring remains blocked.

[Fresh actual API/runtime output](evidence/eaap-020/runtime.json) was produced with
real Spring authorization, PostgreSQL retrieval/RLS and Python LangGraph, using
simulated embeddings/specialists. Component tests mount the real React Flow and
stub only HTTP, using recorded actual EAAP-019 output; they separately demonstrate
move/save/unmount/load/run, invalid execution blocking and repeated revision steps.
These checks do not claim a browser-driven end-to-end interaction.

## Focused validation and review report

```sh
export PATH=/home/hamza/.local/state/eaap-015/tools:$PATH
npm --prefix apps/web test -- --run src/tests/workflow-model.test.ts src/tests/workflow-builder.test.tsx src/tests/multi-agent.test.tsx
npm --prefix apps/web run build
npm --prefix apps/web run lint
npm --prefix apps/web audit
python3 -m deploy.scripts.check
git diff --check
# Optional reproduction of the unchanged real backend used by the editor:
export TOOLS=/home/hamza/.local/state/eaap-015
export JAVA_HOME="$TOOLS/jdk" MAVEN_USER_HOME="$TOOLS/maven"
services/agent-runtime/.venv/bin/python evaluation/multi_agent_demo.py \
  --offline --maven-repo "$TOOLS/m2" --report /tmp/eaap-020-runtime.json
```

- **Passed:** 30 focused schema/persistence/component tests; TypeScript/production
  build, ESLint, source/secret and diff gates. The unchanged EAAP-019 runner also
  passed its 2 unit and 3 actual Spring/PostgreSQL/Python integration cases.
- **Dependency check:** installation exposed existing `cross-spawn`/`minimatch`
  transitive advisories. Compatible lockfile updates to 7.1.2/11.0.13 clear them;
  pinned frameworks remain unchanged. [Actual npm audit](evidence/eaap-020/dependency-audit.json)
  reports zero vulnerabilities. No automatic major upgrade was applied.
- **Security:** strict imported/stored JSON validation, escaped text rendering,
  current tenant storage key and question-only authenticated execution. Client
  validation is a UI constraint, never an authorization decision. Existing trusted
  retrieval, source identity, RLS, approvals and execution limits remain unchanged.
- **Performance:** fixed three-node canvas, ≤5 candidate edges, bounded import,
  no polling/streaming or added API calls. Measured eager bundle was 571.93 kB;
  lazy loading keeps the main JS at 314.62 kB plus a 259.05 kB editor chunk loaded
  only on demand (gzip 93.66/89.33 kB). No caching infrastructure is added.
- **Files:** `workflows/model.ts` owns schema/validation/local persistence;
  `WorkflowBuilder.tsx` owns editor state and API composition; `MultiAgentOutput.tsx`
  shares existing results with the standalone demo. Console/CSS wire the view;
  package/lock pin the library and compatible security fixes. Two focused test
  files cover schema, persistence and UI; README/task docs and runtime/audit evidence
  provide reproduction. Existing backend modules are unchanged.
- **Limitations/deviations:** fixed topology; labels/positions do not configure
  specialists. Local-only layout storage. Real browser pointer/visual acceptance,
  live LLM behavior and streaming remain unverified/out of scope. Build emits a
  non-fatal vendor `react-compiler-runtime` “use no memo” directive warning.
  No future milestone work. No scope deviations.
- **Git/review:** commit/push and unmerged PR are reported at delivery. Human review
  should inspect validator, question-only boundary and display-only settings.
