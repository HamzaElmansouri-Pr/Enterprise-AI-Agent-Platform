# EAAP-016 — Controlled Gemini inference and tenant Settings

Current direction: Gemini 3.1 Flash-Lite with tenant-specific encrypted API keys,
approved on 2026-11-28. See the operator-direction and Gemini validation sections
below. Earlier Ollama sections are retained as historical investigation evidence.
Live Gemini acceptance remains deferred; the offline checkpoint below supersedes earlier delivery gates.

## Baseline discovery before implementation

On 2026-11-27 fetched origin; latest master is
`04672591927245a3a143d5f19a5df0f86842d0ec` (merged PR #18). Initial tree clean on
EAAP-015; branch `feat/eaap-016-local-ollama` starts from this master. Ignored local
knowledge configuration and the healthy V8 development database are preserved.

Existing path: JWT/current membership and agent authorization in Spring → quota
admission → authorized E5/pgvector evidence → persisted run/conversation request
identity → shared LangGraph → one OpenAI adapter call → Pydantic/source validation
→ independent Spring validation → durable result → React. Proposals use a second
existing four-node graph and trusted separate-manager approval/execution. No model
owns database, authorization or business-action authority.

Inspected execution/proposal contracts, graph/state/service/adapters, Spring
validation/persistence, migrations, conversation request replay, evaluation lab,
Compose and accepted ADRs. Existing run CHECK and Spring validators admit only
the exact OpenAI snapshot. Supporting honest local identity requires a new forward
migration; old migrations must remain unchanged. Existing deadlines: provider≤40s,
graph 45s, Spring 50s. History≤6 completed pairs/8000 characters; quotas unchanged.

Host discovery: Ollama 0.34.4 on127.0.0.1:11434; no running model initially.
Ryzen 7 PRO4750U, 8 cores/16 threads, x86_64, integrated Radeon, no assumed dedicated
GPU capacity. RAM 15 GiB, available≈8GiB, swap8GiB. Installed qwen3:8b Q4_K_M
(5225388164 bytes), qwen3:14b (9276198565), gpt-oss:20b (13793441244).
Selected smallest installed qwen3:8b, digest
`500a1f067a9f782620b40bee6f7b0c89e17ae61f686b92c24933e4ca4b2b8b41`.
Native context metadata 40960. No model downloads or removals.

First real synthetic smoke used native /api/chat, schema, stream=false,
think=false, CPU 4threads, context 8192, output 128, no retries. Actual answer:
"The registration fee is 250 MAD." with S1; 52 prompt/24 output tokens,
27.746s wall including 15.510s load. This is a feasibility observation, not
multilingual quality or full application acceptance.

Plan: explicit provider factory preserving default hosted-disabled behavior;
bounded native adapter over a private Unix socket; narrow host relay to existing
loopback daemon without listener/firewall changes; fixed selected local model;
shared graphs/source validators; forward model-identity compatibility; isolated
local evaluation, actual application/conversation smoke and all required regression
and restore checks. No paid calls. Implementation and acceptance evidence follows below; final acceptance remains pending independent review.


## Implemented scope

- `execution/ollama.py` implements the existing answer/proposal interfaces with
  native schema-constrained chat, strict bounded JSON and real nullable usage.
  `provider.py` selects explicitly; OpenAI adapter logic is unchanged.
- `execution/relay.py` offers only fixed bounded chat over a protected Unix
  socket to the existing loopback daemon, checking the reviewed digest first.
  `compose.ollama.yaml` mounts that socket only into Python. Pilot startup
  rejects local provider settings.
- Spring requires the configured model identity, preserves independent source
  validation and persists `ollama:qwen3:8b` through forward V10. No prior
  migration, tenant policy or authorization boundary is changed.
- `evaluation/local.py` provisions fresh Atlas data and captures real local
  outputs, citation identities, usage, replay, creator privacy and an inert
  proposal. Its explicit 18-request cap includes Ask, seed and proposal. The
  existing offline benchmark and semantic review rubric remain separate.
- ADR 0015 and the local operations runbook describe trust, startup, failure and
  resource boundaries. No model selector was added. Existing confirmation text now says configured provider and distinguishes local resource use from possible hosted charges.

## Security and performance assessment

The fixed Unix-to-loopback transport has no arbitrary URL, HTTP redirect,
proxy, pull/delete route, host networking or published Python endpoint. The
local process and relay each serialize requests. Model output cannot authorize
retrieval, approve a proposal or execute a business action. Existing JWT/current
membership checks, creator privacy, FORCE RLS, separate-manager approval, quota
admission, source validation and request replay remain trusted application work.
Positive and negative provider/transport/persistence tests cover these boundaries.

The reviewed 8b model is the smallest installed option. It uses CPU inference,
8192 context positions, four threads, 128 default output tokens and two-minute
keep-alive. No new queue/retry/cache is introduced. A conservative 6000-byte
messages/schema bound rejects excess without truncation. Provider/graph/Spring
deadlines remain 40/45/50 seconds. Host Ollama memory lies outside Python's
container limit; cold load and CPU latency are explicit limitations.

## Completed component validation

Commands use the external approved JDK 21/Node 22 tools described in EAAP-015.
`STATE` denotes `/home/hamza/.local/state/eaap-016`; `TOOLS` denotes
`/home/hamza/.local/state/eaap-015`.

| Commands | Actual result |
| --- | --- |
| `JAVA_HOME=$TOOLS/jdk MAVEN_USER_HOME=$TOOLS/maven ./mvnw -B -ntp -Dmaven.repo.local=$TOOLS/m2 verify` in `services/control-plane` | 103 unit + 186 PostgreSQL integration tests, zero failures/errors/skips; BUILD SUCCESS. |
| `npm --prefix apps/web run lint`; `npm --prefix apps/web run typecheck`; `npm --prefix apps/web test`; `npm --prefix apps/web run build` with Node 22 | Passed; 105 tests across 10 files and production build passed. |
| `services/agent-runtime/.venv/bin/ruff check services/agent-runtime`; `services/agent-runtime/.venv/bin/ruff format --check services/agent-runtime`; `services/agent-runtime/.venv/bin/python -m pytest services/agent-runtime -q` | Lint/format passed; 150 tests passed in 6.58 seconds. Local Unix-socket tests require host socket permission. |
| `python3 -m evaluation validate --dataset evaluation/datasets/core-v1`; `python3 -m unittest discover -s evaluation/tests -q` | Dataset valid; 49 evaluation unit tests passed. |
| `python3 -m pilot.dataset`; `python3 -m unittest discover -s pilot/tests -v` | Accepted Atlas manifest valid; four tests passed. |
| `python3 -m unittest discover -s deploy/tests -v`; `python3 -m deploy.scripts.check` | 19 tests passed; source/secret/header gates passed. |
| `python3 -m deploy.scripts.ingress_smoke` | Real Nginx TCP-peer isolation, forwarding-header stripping, static bypass and retry hints passed. |

The full core-v1 offline experiment completed 72 cases with zero paid calls:

```sh
python3 -m evaluation run --dataset evaluation/datasets/core-v1 --suite all \
  --mode offline --model-dir /home/hamza/.cache/eaap/models/e5-small \
  --output "$STATE/core-evaluation"
python3 -m evaluation compare \
  --baseline evaluation/reports/baseline-core-v1/results.json \
  --candidate "$STATE/core-evaluation/results.json" \
  --output /tmp/eaap-016-core-comparison.json
```

Comparison: compatible, no security regression; 24/24 deterministic boundaries.
Recall@1/3/5 = 0.750000/0.943182/0.977273 and MRR = 0.889646, unchanged from the
accepted baseline. These retrieval measurements are not model quality scores.

## Real inference observed

A real network-isolated Docker LangGraph call through the private relay returned:
"The required documents for registration are a registration form, passport copy,
and academic transcripts." Its authorized source ID was S1, actual model identity
`ollama:qwen3:8b`, usage 187 input/30 output tokens, wall time 22.019 seconds.
This synthetic graph smoke proves real Docker-to-host inference; full application
and multilingual evaluation results are reported separately when completed.

## Recovery finding and correction

The first isolated V10 drill failed its schema preflight because `max(version)`
sorted Flyway text versions lexicographically and selected 9 above 10. The
preflight now selects the last successful versioned migration by `installed_rank`.
No security gate was bypassed and no developer database was touched. The fresh
independent restore drill passed after this correction: 20/20 checks, exact
comparison of all 18 tables (including ten Flyway rows), and nine identity ingress
checks. Total wall time 532.249 seconds. The restored cluster had a distinct system
identifier and preserved knowledge, conversation history and exactly-one approved
task replay. Developer data was not used.

```sh
python3 -m deploy.scripts.acceptance \
  --source-config "$STATE/recovery-source-final/pilot.json" \
  --destination-directory "$STATE/recovery-restore-final" \
  --report "$STATE/recovery-final.json"
```

Sanitized [recovery evidence](evidence/eaap-016/recovery.json),
[core comparison](evidence/eaap-016/core-comparison.json) and
[real graph smoke](evidence/eaap-016/real-graph-smoke.json) are retained.
The [partial local experiment](../../evaluation/reports/eaap-016-local-8b-incomplete/report.md)
and its unfilled review form preserve failures without claiming semantic quality.


## Full-context local limitation observed

The initial real application experiment stopped on its first Ask request because
its harness expected HTTP 200. A fresh bounded experiment captured durable
outcomes instead. Ask and four recorded Atlas cases failed at approximately
39.2 seconds; six requests were dispatched including one interrupted turn. The
operator stopped this experiment to avoid repeating the resource failure. Eleven
case outcomes, follow-up and real proposal generation remain unverified.

Ollama daemon timing metadata confirmed cancellation at the upstream deadline.
The earlier relay mapped this to HTTP 503/MODEL_UNAVAILABLE; the final source now
returns HTTP 504/PROVIDER_TIMEOUT and both paths are covered by deterministic
positive/negative Unix transport tests. No timeout was extended, evidence
truncated, provider retried or model substituted. The partial report retains the
original failure codes and explicitly explains this corrected mapping.

The inference run overlapped an isolated recovery rehearsal and used CPU-only
inference on the inspected laptop; these are observations under that load, not
an isolated performance benchmark. A smaller explicit instruction model,
`qwen3:4b-instruct-2507-q4_K_M`, is listed by the
[official Ollama registry](https://ollama.com/library/qwen3:4b-instruct-2507-q4_K_M)
as approximately 2.5 GB. Download/evaluation authorization was requested because
the task forbids unapproved model downloads. No additional model has been
downloaded or selected. Full local application acceptance remains incomplete.


## Development preservation and pending delivery

Read-only aggregate checks confirmed all three user records and all three
memberships match the recorded baseline. Both original uploaded document sources
remain byte-identical. A third development source appeared during the task and
was preserved; the aggregate over all sources therefore correctly differs from
the initial two-source baseline. No developer migration, bootstrap, credential
reset, source deletion or local image rollout has been performed in EAAP-016.

Implementation remains on `feat/eaap-016-local-ollama`, uncommitted and unpushed
while real full-context application acceptance is unresolved. No PR has been
opened or merged. No EAAP-017 work has started. Pending items are the local model
decision, successful real Ask/conversation/proposal evidence, existing-account
browser acceptance, final diff/secret review, commit, push, PR and passing CI.


## Full Atlas browser regression

```sh
python3 -m pilot.run --directory "$STATE/atlas-browser" \
  --model-dir /home/hamza/.cache/eaap/models/e5-small --port 18743 \
  --playwright-package "$TOOLS/browser/package.json" \
  --output "$STATE/atlas-browser-results"
```

The independent HTTPS browser rehearsal passed 39 acceptance groups at widths
375, 768 and 1440, with zero uncaught browser errors. It exercised tenant
selection, knowledge/retrieval, persistent conversations, request recovery,
manual proposal/approval separation, execution replay, deliberate outages,
revocation and throttling. Canceled reads and deliberate outage write failures
remain visible in its network evidence; they are not hidden as zero failures.
This uses the accepted synthetic SDK transport and establishes application
regression behavior, not real local-model quality or human usability.

[Browser evidence](evidence/eaap-016/browser.json), inspected
[desktop agent screen](evidence/eaap-016/agent.png) and
[mobile provider-neutral notice](evidence/eaap-016/viewport-375-ask-an-agent.png)
are retained. The [source manifest](evidence/eaap-016/source-manifest.json)
records source/test fingerprints and explicitly distinguishes the earlier real
8b experiment from subsequent timeout/depth handling corrections. AST comparison
also confirmed the OpenAIProvider implementation is unchanged from accepted
master. No additional application dependency was introduced.

## Deviations and review notes

No approved architectural deviation or model download has occurred. The native
Unix relay is the narrow local transport investigated under the approved task;
it does not authorize a hosted pilot to access this machine. Its operator/group
and digest configuration require review before use. The host model's memory
is not capped by the Python container and client cancellation cannot guarantee
immediate host model cancellation. Local context rejection can occur below the
existing general history maxima; history/evidence is never silently truncated.

Independent human review of factual support, uncertainty, injection behavior and
French/Arabic/Darija fluency remains outstanding. Local proposal generation and
existing-account real inference are not yet accepted. All required regression
rehearsals completed, but real local full-context acceptance and Git/CI delivery
remain pending. No completion or production-readiness claim is made.


## Continuation diagnosis — 2026-11-28

Inspected the current feature branch/diff and preserved all prior uncommitted
work. No recovery, browser, embedding benchmark or other local evaluation was
running. Ollama initially had no loaded model; approximately 10 GiB RAM was
available. The installed inventory/version and loopback-only listener were
unchanged. No additional model was downloaded.

A deliberate isolated native diagnostic used the existing single-turn graph
with the recorded L02 registration question and the same six synthetic passages
(2018 evidence characters; 3463 serialized messages/schema bytes). This is the
single-turn form, whereas the previous L02 used conversation instructions with
empty history. Explicit preload completed in 21.256 seconds. The subsequent warm
chat still timed out at 40.041 seconds. Daemon request timings confirmed one
preload and one canceled chat, without repeated model loading. The loaded model
used 6,662,882,590 bytes, zero GPU memory, context 8192 and four CPU threads.

Approximately 5 GiB RAM remained available after loading. Swap held about 4 GiB;
a one-second vmstat sample measured 72 KiB/s swap-in and zero swap-out. This is
not a sustained paging profile. Since generation did not complete, token counts
and generation speed are unknown. Cold loading and competing rehearsals therefore
do not fully explain the observed warm full-context failure. The accepted
40/45/50-second provider/graph/Spring limits remain unchanged.

[Isolated diagnostic evidence](evidence/eaap-016/isolated-8b-diagnostic.json)
retains the exact observations. Explicit authorization to download only the
recommended 4b instruction model was requested again under the continuation task;
that authorization is still pending. Installed models are preserved.

To make subsequent real measurements auditable, the existing private relay now
emits only native dispatch IDs, byte counts and numeric timing/usage metadata.
It emits no messages, generated content, credentials or arbitrary model strings.
The local evaluator measures existing runtime access-log dispatch counts around
execution, replay and outcome lookup; successful turns require one dispatch and
replay must leave the count unchanged. No application API, graph or provider
architecture was replaced.


Continuation verification: the full Python suite passed 151 tests in 4.76 seconds;
evaluation unit tests passed 50 tests. Ruff lint/format and `git diff --check`
passed. Reconstructing the four saved conversation inputs through the existing
graph with tracing disabled produced 3497, 3700, 3488 and 3652 messages/schema
bytes respectively, all below the unchanged 6000-byte bound. No additional model
inference was used for that reconstruction. These observations do not establish
successful real application acceptance. No commit, push or PR was created.

## Operator direction — Gemini, 2026-11-28

The operator replaced local Ollama inference with `gemini-3.1-flash-lite` and
approved tenant-specific encrypted keys managed by OWNER/ADMIN, with an external
operator master key. The earlier sections describe historical Ollama work, not
the final provider selection. No smaller local model will be downloaded.

Implementation adds the native Gemini REST adapter over existing HTTPX, the
existing shared answer/proposal graphs, an authenticated per-request credential
header, a tenant Settings page and forward V11 encrypted credential storage with
FORCE RLS. The key is never returned, inserted into prompts/history, or saved in
browser storage. Saving a key does not invoke the model. The 40/45/50-second
maximum deadlines, quotas, creator privacy, replay and approval controls remain.
[ADR 0016](../architecture/decisions/0016-tenant-gemini-credentials.md) and the
[operations runbook](../engineering/gemini-operations.md) document this change.

No Gemini key or real Gemini result is available yet. New implementation and
validation are in progress; commit, push, PR and live acceptance remain pending.

## Gemini continuation delivery report — 2026-11-28

### A. Summary

Implemented and locally started the operator-approved Gemini 3.1 Flash-Lite
integration and tenant Settings page. OWNER/ADMIN can save, replace and remove
an encrypted tenant key. Saving performs no hosted call. The original Ollama
implementation and failure evidence remain preserved and inactive in the Gemini
configuration. This is an implementation checkpoint, not completed live acceptance.

The final development application is healthy at `http://127.0.0.1:4173`, with
Spring at `http://127.0.0.1:8080`; Python and PostgreSQL have no published port.
The existing saved launcher account successfully signed in through both the API
and Chromium. No credential reset, bootstrap or data deletion was performed.

### B. Significant files

| Files | Responsibility |
| --- | --- |
| `agent_runtime/execution/gemini.py` | Fixed native Google endpoint, bounded structured answer/proposal contracts, safe usage and dispatch metadata. |
| `execution/json_output.py`, `provider.py`, `service.py`, `api/executions.py` in the Python runtime | Shared strict JSON; explicit provider selection; request-local credentials outside graph state. |
| `providers/domain/ProviderKey.java` | Bounded opaque credential and redacted representation. |
| `providers/application/ProviderSettings.java`, `ProviderCredentialStore.java` | Current membership/manager checks and tenant credential use cases. |
| `providers/infrastructure/ProviderKeyCipher.java`, `JdbcProviderCredentialStore.java`, `ProviderConfiguration.java` | Tenant-bound AES-GCM, parameterized storage and protected external master loading. |
| `providers/api/ProviderSettingsController.java`, `config/SecurityConfiguration.java` | Narrow bearer-only settings API, bounded strict input and metadata-only responses. |
| `ExecutionCredentials.java`, runtime ports, `ProviderHeaders.java`, HTTP adapters and their application wiring | Authorized per-tenant header forwarding; legacy adapters reject unhandled keys. |
| `V11__tenant_gemini_credentials.sql` | FORCE RLS ciphertext table and exact Gemini run identity; V1–V10 preserved. |
| `apps/web/src/features/settings/ProviderSettings.tsx`, API contracts/client and `Console.tsx` | Manager Settings navigation, password input, replacement/removal and safe status/error handling. |
| `compose.gemini.yaml` | Explicit development Gemini selection; master mounted only into Spring; no global provider key. |
| `test_gemini.py`, `ProviderSettingsIT.java`, `ProviderKeyCipherTest.java`, runtime-header/identity tests, `provider-settings.test.tsx` | Positive/negative provider, authorization, tenant isolation, crypto, recovery and UI tests. |
| ADR 0016, Gemini runbook, preflight/backup compatibility and evidence | Approved direction, operations and honest validation/acceptance status. |

Java names above are under `services/control-plane/src/main/java/com/elmacore/agentplatform`
except migrations and tests. Python names are under
`services/agent-runtime/agent_runtime`; the native adapter tests are under its
`tests` directory. Historical Ollama files remain described earlier in this report.

### C. Architecture compliance

Spring owns membership authorization, decryption, retrieval, quotas and durable
results. Existing LangGraph answer/conversation/proposal graphs remain shared.
Python calls only the fixed Google HTTPS endpoint with that request's tenant key.
Keys are excluded from model messages, graph state and run/conversation records.
The accepted OpenAIProvider class is AST-identical to the base commit. No new
application dependency, framework, database, SDK or orchestration system was added.

### D. Security assessment

AES-256-GCM uses fresh 96-bit nonces and authenticated tenant/provider/model/version
identity. The 256-bit master is an external protected file, never a database row,
image layer or browser setting. Keys are not returned or logged; settings responses
contain configuration metadata only. Missing masters disable storage; bad configured
master files fail startup; missing, corrupt or undecryptable tenant keys fail closed.

Tests cover owner/admin writes, member and outsider denial, revocation, strict
malformed/duplicate/extra-field rejection, redacted errors/debug output, FORCE RLS,
nonce uniqueness, tampering, tenant substitution, wrong master, separate-key restore,
parallel tenant keys, private headers and rejection by unsupported adapters.
Saving/removing keys cannot approve or execute a business action. Existing creator
privacy, JWT checks, separate-manager approvals and request replay are preserved.

### E. Performance assessment

No local generation model is required by the selected configuration. Existing E5
retrieval and container memory limits remain unchanged. Credential queries address
one tenant primary-key row; encryption inputs are bounded to 256 bytes. No queue,
cache, retry or provider fallback was introduced. Shared concurrency remains two,
output at most 800 tokens, provider at most 40 seconds (30 by default), graph 45
seconds and Spring 50 seconds. Real Gemini speed, token usage, cost and quality
are not measured yet.

Before developer migration, an authenticated encrypted V8 archive of 151861 bytes
was created and checked in 0.702 seconds. This small local backup is a recovery
precaution, not a production RPO/RTO or off-host backup claim.

### F. Tests and validation

`TOOLS=/home/hamza/.local/state/eaap-015`; Maven commands ran inside
`services/control-plane` with `JAVA_HOME=$TOOLS/jdk`,
`MAVEN_USER_HOME=$TOOLS/maven`, and `-Dmaven.repo.local=$TOOLS/m2`.
Node commands used Node 22 from `$TOOLS/tools`.

| Command | Observed result |
| --- | --- |
| `./mvnw -B -ntp -Dmaven.repo.local=$TOOLS/m2 verify` | Full run: 105 unit + 190 PostgreSQL integration tests, zero failures/errors/skips. Subsequent credential-port guards were separately verified below. |
| Final Docker control-plane `./mvnw -B -ntp package` | 107 unit tests passed after final Java production changes. |
| `./mvnw -B -ntp -Dmaven.repo.local=$TOOLS/m2 -Dtest=LocalModelIdentityTest,HttpExecutionRuntimeTest test` | 13 tests passed, including private header forwarding and rejecting silent key drops. |
| `./mvnw -B -ntp -Dmaven.repo.local=$TOOLS/m2 -Dtest=ProviderKeyCipherTest -Dit.test=ProviderSettingsIT verify` | 2 crypto unit + 5 real PostgreSQL integration tests passed with Gemini selected in Spring. Includes independent credential-row restore and separate-master decryption. |
| `services/agent-runtime/.venv/bin/python -m pytest services/agent-runtime -q` | 174 tests passed in 8.78 seconds. |
| `services/agent-runtime/.venv/bin/python -m pytest services/agent-runtime/tests/test_gemini.py -q` | Final 22 adapter tests passed after standalone HTTP logger suppression; no live HTTP provider calls. |
| `services/agent-runtime/.venv/bin/ruff check services/agent-runtime`; `.../ruff format --check services/agent-runtime` | Passed. |
| `npm --prefix apps/web run lint`; `npm --prefix apps/web test`; `npm --prefix apps/web run build` | Passed; 109 tests across 11 files; TypeScript and production build passed. |
| `python3 -m unittest discover -s deploy/tests -q`; `python3 -m unittest discover -s evaluation/tests -q`; `python3 -m unittest discover -s pilot/tests -q` | 19, 50 and 4 tests passed respectively. |
| `python3 -m evaluation validate --dataset evaluation/datasets/core-v1`; `python3 -m pilot.dataset` | Both accepted datasets valid. Earlier offline retrieval measurements remain separate from Gemini quality. |
| `python3 -m deploy.scripts.check`; `git diff --check` | Passed; Gemini credential pattern added to the source gate. 138 internal Markdown references checked. |
| `/home/hamza/.local/state/eaap-015/tools/node /tmp/eaap-gemini-browser.mjs` | Actual existing launcher browser login, tenant selection, Settings, password input, sign-out, zero browser credential storage, no horizontal overflow at 375px and zero uncaught errors. No generation request was sent. |
| `python3 /tmp/eaap-gemini-dev-check.py` | Actual existing login/settings API: 200; master available; schema V11; user, membership and original-source fingerprints preserved. |

The V11 independent rehearsal used:

```sh
python3 -m deploy.scripts.acceptance \
  --source-config /home/hamza/.local/state/eaap-016/gemini-recovery-source/pilot.json \
  --destination-directory /home/hamza/.local/state/eaap-016/gemini-recovery-restore \
  --report /home/hamza/.local/state/eaap-016/gemini-recovery.json
```

It passed 20/20 checks in 412.229 seconds, with exact row comparisons across all
19 tables and zero paid provider calls. It used independent synthetic clusters
with hosted inference disabled. Its images preceded the final Gemini telemetry
and legacy-port guards; schema/recovery code was unchanged. Those refinements
were separately tested above. The full drill's credential table was empty;
`ProviderSettingsIT` separately restored an actual synthetic ciphertext row and
verified decryption requires the external master. Neither result claims live
Gemini acceptance.

[Recovery evidence](evidence/eaap-016/gemini-v11-recovery.json),
[development preservation](evidence/eaap-016/gemini-development.json) and
[actual Settings browser evidence](evidence/eaap-016/gemini-settings-browser.json)
contain no keys, tokens, passwords or developer document text. The protected
local backup, master, configuration and logs remain outside source control.

Initial new-route tests exposed missing narrow security matchers and shared test
signing-key cleanup; both were corrected before the successful full run. The
credential restore test initially hit Docker's mounted-tmpfs archive-copy behavior;
its synthetic ciphertext fixture now transfers through bounded base64 exec, with
no plaintext archive on disk. Final negative tests were not removed or weakened.

### G. Git evidence

Branch: `feat/eaap-016-local-ollama` (historical designated name retained).
Base commit: `04672591927245a3a143d5f19a5df0f86842d0ec`.
Remote: `https://github.com/HamzaElmansouri-Pr/Enterprise-AI-Agent-Platform.git`.
No continuation commit, push or PR has been created. The earlier EAAP-016 delivery
gate requires successful real acceptance first; the tree remains preserved and
uncommitted. No merge was performed.

### H. Approved direction change

The operator explicitly chose hosted Gemini instead of local Ollama and approved
per-tenant encrypted keys managed by OWNER/ADMIN with an external master. No
smaller Ollama model was downloaded, and no installed model was removed.

### I. Known limitations

No Gemini key has been supplied for agent-run live acceptance. Actual model
availability, real grounded Ask/follow-up/proposal behavior, usage, latency,
multilingual quality and real-call replay evidence remain unverified. Human
semantic and grounding review remains mandatory. No quality scores are invented.
The operator was asked to enter a key through Settings and separately authorize
at most 12 live requests; no reply or spending authorization is inferred.

Master rotation/re-encryption and production Gemini pilot enablement are not
implemented. The existing hardened pilot still rejects Gemini selection. Preserve
the external master separately when backing up; loss or replacement of it makes
saved keys undecryptable. Keys necessarily exist transiently in authorized process
memory; buffer clearing cannot erase immutable string copies. Removal cannot
cancel an inference already holding the credential.

### J. Review and next step

Enter the key through Settings in the intended tenant; never paste it into chat.
Then complete bounded real Spring → LangGraph → Gemini acceptance and independent
semantic review. Finish the final delivery checks, commit, push and open the PR
against master only after successful live acceptance. Stop after EAAP-016 for
independent review. No EAAP-017 implementation has started.


## EAAP-017 prerequisite checkpoint — 2026-12-12

The current approved task explicitly permits delivery with **live Gemini inference
deferred**, superseding the earlier live-acceptance delivery gate above. No hosted
calls were made and no real-model quality or integration acceptance is claimed.
Encrypted tenant credentials, Settings and provider boundaries are preserved.

Fetched origin: master remains `04672591927245a3a143d5f19a5df0f86842d0ec`.
Implementation was already committed as
`2c3b1abb8ff26d9a63697de8480f6694d7cb3307`, and both remote EAAP-016 branches
already point to it. The working tree was clean. No untracked sensitive files were
found; ignored `.env` is preserved. `python3 -m deploy.scripts.check` passed.

Focused offline validation (same tool paths as section F):

- `services/agent-runtime/.venv/bin/python -m pytest services/agent-runtime/tests/test_gemini.py -q`: 22 passed.
- Maven `-o -B -ntp -Dmaven.repo.local=$TOOLS/m2 -Dtest=ProviderKeyCipherTest,LocalModelIdentityTest,HttpExecutionRuntimeTest -Dit.test=ProviderSettingsIT clean verify`: 15 unit and 5 PostgreSQL integration tests passed.
- Dataset validation: `python3 -m evaluation validate --dataset evaluation/datasets/core-v1` passed.

The first sandbox run could not open local sockets. A subsequent run exposed a
stale generated V12 migration from an unrelated branch; clean verify removed that
build artifact and passed without changing tracked code or weakening tests.
GUI, paid model calls and unrelated deployment rehearsals were skipped as requested.

This documentation checkpoint is delivered separately on the existing EAAP-016
branch. EAAP-017 will use a documented stacked branch based on this checkpoint;
neither PR is to be merged automatically. Earlier statements that no commit exists
or that live inference is required before opening a PR are historical evidence.
