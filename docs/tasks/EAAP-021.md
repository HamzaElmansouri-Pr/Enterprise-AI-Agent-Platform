# EAAP-021 — Professional dashboard & portfolio showcase

Approved scope: the attached EAAP-021 specification and the portfolio MVP rules.
Base: clean `master` at `c9b268204d1e71ad530d6ead3f0f375a9c11736d`, matching fetched
`origin/master`; EAAP-020 and its Docker fix were already merged. Work stays on
`feat/eaap-021-dashboard-showcase`; the resulting PR must remain unmerged.

## A–C. Result, files and architecture

The console now has SVG sidebar icons, refined active states, responsive overview
cards, an actual-time activity chart, outcome distribution, measured retrieval
comparison, agent detail navigation and labeled recent synthetic activity.
Existing loading/error/empty states and first-use guidance remain available.

- `apps/web/src/features/dashboard/Dashboard.tsx` composes bounded authorized API
  records, capability navigation and agent quick links. `Evidence.tsx` renders
  public synthetic session evidence and published benchmark results.
- `showcase.json` records actual seed operation timestamps/durations; it is
  explicitly **not live tenant telemetry**. `benchmark.json` copies EAAP-017's
  published dense/lexical/hybrid MRR without claiming improved hybrid quality.
- `Console.tsx`, `Agents.tsx`, `Icon.tsx` and `index.css` provide navigation,
  focused agent selection and presentation. The real browser exposed a stale
  detail selection; a component key and regression test repair list navigation.
  Scoped canvas button padding restores visible React Flow control icons.
- `showcase/seed.py` and three synthetic documents provide the optional fixture;
  `showcase/capture.mjs` drives the actual local browser without HTTP response mocks.
- Dashboard tests, the App navigation regression and seed safety tests cover the
  changed behavior. Six screenshots, README and this report provide review evidence.

No backend/API contract, database schema, dependency or architecture changes.
Spring retains authorization/persistence/approvals; Python retains bounded
execution; React only displays existing data and invokes existing operations.

## Demo and data provenance

The optional seed creates `EAAP Showcase v1 · synthetic`: Admissions Assistant,
Researcher, Analyst and Reviewer; three READY documents; nine associations to the
first three agents; two proposals and one independently approved follow-up task.
The Reviewer deliberately has no knowledge. Its stored run fails with
`INSUFFICIENT_KNOWLEDGE` before provider invocation. Successful execution is the
real approved tool task, not a fabricated successful LLM run.

Actual dense retrieval → bounded calculation **250 × 3 = 750 MAD** → separate
ADMIN approval → idempotent Tool Gateway execution succeeds. The real LangGraph
returns the deterministic specialist workflow and Reviewer PASS. Those results
remain transient; the bundled snapshot labels the recorded session separately.

Rerunning the seed verified identical agent/document/proposal/task counts
**4 / 3 / 2 / 1**, plus unchanged failed-run, proposal and task identities.
Credentials remain in an owner-readable file outside source control. README
explains opt-in, setup, separate reviewer login and fresh `--instance v2` reset
without deleting existing data. Counts are checked in the dedicated fixture;
manual record creation there changes the expected proof.

## D. Security assessment

The seed uses the existing offline identity operator, invitation acceptance,
authentication, tenant APIs and independent manager approval. No direct SQL,
RLS bypass, role escalation endpoint, security setting change or model-generated
authorization. Secrets travel through private files/environment and memory;
bootstrap logs are suppressed. Synthetic content contains no actual personal data.

Positive/negative offline checks cover explicit opt-in, allowed loopback origin,
userinfo/query/path rejection, bounded instance names, private credential modes,
symlink refusal, redirect rejection and sanitized API errors. Dashboard tests
cover MEMBER restrictions, current-tenant bounded requests, pagination and
unavailable live records. Existing integration tests verify authenticated
cross-tenant/role enforcement and deterministic workflow behavior.

## E. Performance assessment

Overview makes five existing parallel first-page requests (four for MEMBER), each
bounded to 20 records. There is no polling, analytics aggregation, new SQL/index,
unbounded list or cache. Existing lazy workflow loading remains. Measured build:
main JS approximately 324 kB (97 kB gzip), editor 259 kB (89 kB gzip). Seed uses
three tiny TXT files and local CPU E5; browser captures total approximately 1.7 MiB.
The duration chart represents a single recorded session, not a latency benchmark.

## F. Validation

Run from repository root; Node 22, the existing Python development environment,
Java 21, Maven cache and Docker are prerequisites for the relevant commands.

```sh
npm --prefix apps/web run build
npm --prefix apps/web run lint
npm --prefix apps/web test
services/agent-runtime/.venv/bin/ruff check --config services/agent-runtime/pyproject.toml showcase
services/agent-runtime/.venv/bin/python -m pytest showcase/tests -q
services/agent-runtime/.venv/bin/python -m showcase.seed --allow-local-demo --write-snapshot
node showcase/capture.mjs
python3 -m deploy.scripts.check
git diff --check
# Existing focused unit + actual Spring/PostgreSQL/Python integration runner:
export TOOLS=/home/hamza/.local/state/eaap-015
export JAVA_HOME="$TOOLS/jdk" MAVEN_USER_HOME="$TOOLS/maven"
export PATH="$JAVA_HOME/bin:$PATH"
services/agent-runtime/.venv/bin/python evaluation/multi_agent_demo.py \
  --offline --maven-repo "$TOOLS/m2" --report /tmp/eaap021-api.json
```

Passed: TypeScript/production build, ESLint, **146 frontend tests**, **nine seed
safety tests**, **two backend unit tests and three integration cases**, repeated
real seed idempotency, source/secret and diff gates. `npm --prefix apps/web audit --json` reports zero
vulnerabilities (network access was required). The build retains the existing
non-fatal vendor `react-compiler-runtime` directive warning. No paid provider calls.

The real Chromium walkthrough verifies authenticated tenant selection, exact-agent
detail navigation, list navigation, live dense search, approved tool replay,
Reviewer PASS, workflow save/reset/load and actual fixed-graph completion, plus
390px dashboard without horizontal overflow. Captures are 1440px wide, full-page:
`dashboard.png`, `agents.png`, `knowledge-rag.png`, `tool-calling.png`,
`multi-agent.png`, `workflow-builder.png` under `docs/images/`. Each image was
opened for visual inspection; the misplaced initial viewport capture and squeezed
canvas icons were corrected and retaken. See [browser evidence](evidence/eaap021/browser.json).

## G–J. Delivery, deviations, limitations and review

Git evidence: feature branch above; actual commit SHAs, push status and unmerged
PR link are recorded in the delivery response/PR. Human acceptance remains pending.
No scope deviations or future milestones implemented.

Limitations: deterministic specialist/planning behavior; no real-model quality
validation. Citation PASS is identity checking, not truth verification. Only
supported record types are seeded; transient workflow runs are not persisted.
Dashboard history is a public bundled synthetic snapshot visible to any tenant,
clearly labeled as such. Live counts are bounded pages, not invented aggregate
execution/workflow totals. No new dark-mode system. Seed assumes a dedicated demo
tenant and stops on conflicting idempotency evidence. Playwright is reused from
the existing workspace installation; its package path is configurable and no new
browser dependency is added to the application.

Review focus: data-source labels, seed's independent approval path, no provider
invocation, screenshot contents, mobile overflow and unchanged backend boundaries.
