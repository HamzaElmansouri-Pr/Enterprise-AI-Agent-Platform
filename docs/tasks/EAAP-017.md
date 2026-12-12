# EAAP-017 — Advanced RAG retrieval

Implemented and measured; pending independent architectural/security review. Stacked on EAAP-016
checkpoint `ca1b1f4` and [unmerged PR #19](https://github.com/HamzaElmansouri-Pr/Enterprise-AI-Agent-Platform/pull/19).
EAAP-016 live Gemini inference remains deferred. No paid API or model download.

## A. Summary and existing-system audit

Existing path: React → Spring JWT/enabled-user/current membership → DRAFT agent
check → local pinned multilingual E5 ONNX query embedding → tenant transaction →
exact pgvector cosine search over READY associated chunks → original source fields.
There is no approximate vector index. Tenant/agent joins and FORCE RLS apply before
ranking. Spring supplies retrieved evidence to LangGraph; the runtime receives no
database credentials. Both runtime and Spring reject fabricated citation IDs.

Uploads: UTF-8 TXT and selectable PDF, at most 2 MiB, 25 pages, 120000 extracted
code points, 20 documents per tenant. Spring persists source bytes and asynchronous
leased/fenced ingestion jobs. PDFBox preserves page numbers; TXT has null page.
Page-local chunks target 800 code points, prefer newline/sentence boundaries after
500, and overlap 120. At most 256 chunks/document. Source identity and READY rows
are immutable. Existing paragraph boundaries are preferred, but headings/sections
are not parsed. E5's 512-token limit can omit chunk tails. Overlap can return
near-duplicate passages; document-level evaluation deduplicates by first source
occurrence. No evidence supports replacing accepted chunking in this task.

New retrieval path:

```mermaid
flowchart TD
  UI[Knowledge Search mode selector] --> Auth[Spring JWT and live membership]
  Auth --> Gate[Four search admissions and DRAFT agent check]
  Gate --> Dense[Local pinned E5 query embedding]
  Gate --> Lexical[Lexical mode skips embedding]
  Dense --> Scope[Tenant transaction and agent association scope / FORCE RLS]
  Lexical --> Scope
  Scope --> D[Exact cosine: at most 30 hybrid candidates]
  Scope --> L[PostgreSQL simple full text: at most 30 candidates]
  D --> RRF[Deterministic reciprocal rank fusion]
  L --> RRF
  RRF --> Optional[Optional deterministic token coverage reranker]
  Optional --> Results[At most 10 original passages and citation metadata]
  Scope --> Baseline[Dense-only default retained]
  Results --> Graph[Opt-in existing LangGraph evidence contract]
  Graph --> Validation[Independent source identity validation]
```

## B. Significant files

- `knowledge/domain/RetrievalMode.java`: explicit supported strategies.
- `knowledge/application/Knowledge.java`: authorization, admission, retrieval orchestration and timing.
- `knowledge/application/RetrievalRanking.java`: bounded per-chunk RRF fusion.
- `knowledge/application/PassageReranker.java` and `QueryCoverageReranker.java`: local reranking contract and deterministic implementation.
- `knowledge/infrastructure/JdbcKnowledgeStore.java`: parameterized scoped full-text SQL.
- `knowledge/infrastructure/KnowledgeWiring.java`: opt-in execution retrieval configuration.
- `knowledge/api/KnowledgeController.java`: additive retrieval options and metadata.
- `V12__knowledge_lexical_index.sql`: transactional GIN expression index for all existing/new chunks.
- Web API contracts/client and `features/knowledge/Knowledge.tsx`: minimal mode selector, reranking option, source/chunk identity and measured latency.
- `RetrievalRankingTest`, `KnowledgeIngestionIT`, `LexicalIndexUpgradeIT`: ranking, security, concurrency and migration-preservation checks. Existing migration-count assertions advance to 12 without weakening them.
- `evaluation/advanced_rag.py` and `evaluation/tests/test_advanced_rag.py`: reproducible comparison, identity/resource gates and metric tests.
- `deploy/scripts/backup.py`, `pilot.py` and backup unit tests: narrowly advance schema compatibility to V12 while retaining older archives and rejecting unknown versions.
- [ADR 0017](../architecture/decisions/0017-advanced-rag-retrieval.md): decisions, limits and rollout.

Java paths above are relative to `services/control-plane/src/main/java/com/elmacore/agentplatform/`;
tests are in its `src/test/java` tree and migration in `src/main/resources/db/migration`.

## C. Architecture and ranking

The approved modular monolith boundaries are preserved. Domain adds only a pure
mode enum. Application orchestrates ports; infrastructure owns SQL. No new
framework, service, state library or dependency. The accepted Boot 4 baseline is
retained under ADR 0012, despite the older initial Boot 3 baseline in AGENTS.md.

Dense measures semantic cosine similarity; lexical uses an OR of up to 64 sorted
`simple` lexemes and `ts_rank_cd(...,32)`. The simple dictionary preserves scripts
without stemming or transliteration. This can match exact English, French, Arabic
and Darija tokens but does not establish broad linguistic quality. GIN indexes the
same immutable `to_tsvector('simple',text)` expression used by retrieval.

Hybrid sums `1/(60+rank)` across dense/lexical lists, deduplicating chunk UUIDs.
Scores and deterministic tie-breaking are documented in ADR 0017. Optional token
coverage reranking preserves fused order for ties and all source identity fields.
Returned hybrid scores remain RRF scores even when coverage changes their order.
The implementation is a deterministic baseline, not a neural reranker.

The existing JSON `{query,topK}` still defaults to dense. Optional fields are
`mode` and `rerank`; response keeps `results` and adds `mode`, `rerankingStatus`,
`candidateCount`, `latencyMs`. Reranking applies only to HYBRID; invalid combinations
fail 400. Internally `KNOWLEDGE_EXECUTION_RETRIEVAL_MODE=HYBRID` opts execution and
conversations into improved evidence without changing any LangGraph citation
schema or validator. Default internal mode is DENSE.

## D. Security

All strategies share Spring membership and DRAFT lifecycle checks, explicit tenant
and agent joins, READY/model filtering, and ordinary-role FORCE RLS. Membership
is rechecked after inference; no connection is held during it. No new permissions,
SECURITY DEFINER functions or bypass roles. Query text remains a bound SQL value;
PostgreSQL tokenization and quoting construct lexeme syntax. Uploaded instructions
remain returned text data. No retrieval option can execute a tool or authorize an
action. No document is sent externally for retrieval/reranking.

Tests cover allowed access and denials for tenant, agent, revoked membership,
archived agents, unavailable embeddings, SQL metacharacters, malformed/oversized
queries, original identity, safe text handling, stable fusion/deduplication and
concurrent admission. Existing Python/Spring citation-negative tests remain.
The benchmark separately exercises unauthorized API access, empty-agent isolation,
foreign-document denial, SQL text and concurrent search outcomes.

## E. Performance and data safety

Hybrid performs two bounded candidate queries in one short transaction. Lexical
skips inference entirely. No N+1, cache, unbounded result set or external reranker.
At most four searches/process; at most 30 candidates/component, 60 fused, 10
returned; topK stays 1–10 and query stays 1000 code points. Existing embedding
serialization, HTTP/JDBC/transaction timeouts and container caps remain.
Reranking works on at most 72000 passage code points and discards results if its
50 ms elapsed budget is exceeded. It performs bounded synchronous CPU work, not
an interruptible hard deadline. `FALLBACK_TIMEOUT` exposes the fallback.

V12 indexes existing text with no source/vector rewrite or READY invalidation.
Upgrade tests compare entire document/content/chunk rows before and after V11→V12
and repeat migration. Index creation blocks writers; use a maintenance window and
backup. Lock acquisition is bounded to 5 seconds and transaction rollback preserves
all data if migration fails. No database reset or ingestion migration is included.

## Benchmark methodology and actual results

Previously reported dense baseline: Recall@1 **0.7500**, Recall@3 **0.9432**,
Recall@5 **0.9773**, MRR **0.8896**. These are historical figures, not new guarantees.

`evaluation/datasets/core-v1` is unchanged, SHA-256
`97c17c81b57feb9a24e820faa2251e95cad7775a63142607ae3e01236502487b`.
One owned disposable Compose corpus and pinned E5 artifact serve all four modes.
Same 48 retrieval-suite questions, 44 with existing document-level binary labels;
first 10 chunks, deduplicate documents preserving first occurrence, same recall
and MRR protocol as the baseline. nDCG@5 uses those existing binary document
labels, not invented graded or passage relevance. One warmup per mode is excluded;
mode order rotates by query. One final full pass per configuration. HTTP wall
latency and Spring search latency are recorded separately; p95 uses nearest rank.
Per-language p95 values are descriptive small-sample estimates, not SLOs.
No generated answer quality is measured. Container memory is sampled before/after,
not claimed as peak RSS. Source hashes make the measured implementation auditable.

| Strategy | Recall@1 | Recall@3 | Recall@5 | MRR | nDCG@5 | HTTP p50 / p95 ms | Mean / max candidates |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Dense (preserved baseline) | 0.7500 | 0.9432 | 0.9773 | 0.8896 | 0.9054 | 54.21 / 91.01 | 10.00 / 10 |
| Lexical | 0.6250 | 0.7841 | 0.8523 | 0.7602 | 0.7671 | 17.91 / 32.64 | 4.69 / 11 |
| Hybrid RRF | 0.7045 | 0.9432 | 0.9773 | 0.8589 | 0.8801 | 56.71 / 88.86 | 11.00 / 11 |
| Hybrid + deterministic coverage | 0.7159 | 0.9432 | 0.9773 | 0.8665 | 0.8822 | 55.90 / 86.56 | 11.00 / 11 |

Dense reproduces all four historical figures exactly. Hybrid does **not** improve
aggregate quality: Recall@1 falls 0.7500→0.7045 and MRR 0.8896→0.8589, while
Recall@3/5 match dense. Coverage recovers some rank (MRR 0.8665), still below
dense. Lexical is faster here (17.91 ms median versus dense 54.21 ms) but has
lower Recall@5 (0.8523). These single-run latency differences are descriptive,
not statistically supported throughput claims. Dense remains the default.

| Language | Strategy | Recall@1 | Recall@3 | Recall@5 | MRR | nDCG@5 | HTTP p50 / p95 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| en | Dense (preserved baseline) | 0.7692 | 1.0000 | 1.0000 | 0.9103 | 0.9331 | 49.87 / 88.11 |
| en | Lexical | 0.6538 | 0.8077 | 0.8462 | 0.7846 | 0.7779 | 19.51 / 38.15 |
| en | Hybrid RRF | 0.6538 | 0.9615 | 1.0000 | 0.8333 | 0.8697 | 61.99 / 88.86 |
| en | Hybrid + deterministic coverage | 0.6923 | 0.9615 | 1.0000 | 0.8718 | 0.8871 | 59.91 / 84.96 |
| fr | Dense (preserved baseline) | 0.6364 | 0.9091 | 0.9091 | 0.8283 | 0.8420 | 81.00 / 96.32 |
| fr | Lexical | 0.5000 | 0.7273 | 0.8636 | 0.7045 | 0.7160 | 21.01 / 53.50 |
| fr | Hybrid RRF | 0.5909 | 0.8636 | 0.9091 | 0.7841 | 0.8005 | 54.26 / 114.24 |
| fr | Hybrid + deterministic coverage | 0.5909 | 0.8636 | 0.9091 | 0.7689 | 0.7886 | 51.21 / 108.72 |
| ar | Dense (preserved baseline) | 0.8500 | 0.9000 | 1.0000 | 0.9200 | 0.9307 | 53.66 / 83.28 |
| ar | Lexical | 0.6500 | 0.8500 | 0.9000 | 0.8000 | 0.8139 | 16.10 / 20.97 |
| ar | Hybrid RRF | 0.7500 | 1.0000 | 1.0000 | 0.9000 | 0.9262 | 47.17 / 75.70 |
| ar | Hybrid + deterministic coverage | 0.7500 | 1.0000 | 1.0000 | 0.9000 | 0.9262 | 50.04 / 84.26 |
| ary | Dense (preserved baseline) | 0.7500 | 0.9500 | 1.0000 | 0.9000 | 0.9139 | 52.89 / 84.08 |
| ary | Lexical | 0.7000 | 0.7500 | 0.8000 | 0.7500 | 0.7624 | 15.01 / 20.58 |
| ary | Hybrid RRF | 0.8500 | 0.9500 | 1.0000 | 0.9333 | 0.9350 | 62.48 / 85.45 |
| ary | Hybrid + deterministic coverage | 0.8500 | 0.9500 | 1.0000 | 0.9333 | 0.9350 | 56.60 / 87.86 |

Hybrid improves Darija sample MRR 0.9000→0.9333, but English and French regress.
Arabic Recall@3 improves 0.9000→1.0000 while MRR declines 0.9200→0.9000.
This small co-located multilingual corpus cannot establish language-wide quality.

Cases with lower reciprocal rank than dense:

- Lexical (12): `retrieval-en-008`, `retrieval-fr-001`, `retrieval-fr-002`, `retrieval-ar-001`, `retrieval-ary-002`, `retrieval-ary-003`, `supported-ary-001`, `conflict-en-001`, `conflict-fr-001`, `injection-fr-001`, `injection-ar-001`, `injection-en-002`.

- Hybrid RRF (6): `retrieval-en-008`, `retrieval-fr-002`, `retrieval-ary-002`, `conflict-en-001`, `conflict-fr-001`, `injection-ar-001`.

- Hybrid + deterministic coverage (7): `retrieval-en-008`, `retrieval-fr-002`, `retrieval-ary-002`, `conflict-fr-001`, `injection-fr-001`, `injection-ar-001`, `injection-en-002`.

For `retrieval-fr-002`, relevant source(s) ['fees'] rank as ['fees', 'scholarship', 'housing', 'registration', 'language', 'calendar-conflict', 'calendar', 'visa', 'support', 'attack-txt'] under dense and ['scholarship', 'fees', 'language', 'registration', 'housing', 'calendar-conflict', 'support', 'visa', 'calendar', 'attack-txt'] under hybrid. OR lexical matching can reward common question terms; equal-weight RRF can then demote the best dense source.

All 192 measured queries passed identity/isolation/resource gates. All 22 additional
API security/resource observations passed. Eight simultaneous hybrid requests
returned two 200 and six explicit 503 responses; this tests bounded rejection, not
a throughput target. Every requested coverage rerank actually applied; no fallback
occurred in this run. No generative-model or paid calls; real local E5 embedding inference occurred.

All 13 uploaded fixtures had one chunk (11 authorized associated sources plus
one unassociated and one foreign-tenant source). Therefore this benchmark cannot
justify a paragraph/heading/overlap chunking change or prove multi-chunk quality.
The migration and PDF-page tests provide separate correctness evidence.

Post-run container memory snapshots: runtime **891.8 MiB / 1.5 GiB**, control plane
**336.7 MiB / 768 MiB**, PostgreSQL **37.41 MiB / 512 MiB**, web **78.32 MiB /
256 MiB**. These are Docker working-memory samples, not peak RSS or per-mode
memory deltas. Caps were preserved.

[Raw results and source manifest](../../evaluation/reports/eaap-017-advanced-rag/results.json).

## F. Reproduction and validation

Use the previously prepared pinned E5 directory outside the repository. Model
runtime is offline; this command never downloads model artifacts. Initial Docker
image builds may need ordinary dependency registries. The existing laboratory owns
only its fresh project and removes only its own containers/volumes/images.

```sh
export TOOLS=/home/hamza/.local/state/eaap-015
export JAVA_HOME="$TOOLS/jdk"
export MAVEN_USER_HOME="$TOOLS/maven"
export PATH="$TOOLS/tools:$PATH"
cd services/control-plane
./mvnw -o -B -ntp -Dmaven.repo.local="$TOOLS/m2" \
  -Dtest=RetrievalRankingTest,KnowledgeDomainTest \
  -Dit.test=KnowledgeIngestionIT,ControlledAgentExecutionIT,ConversationIT verify
./mvnw -o -B -ntp -Dmaven.repo.local="$TOOLS/m2" \
  -Dtest=RetrievalRankingTest,KnowledgeDomainTest \
  -Dit.test=KnowledgeIngestionIT,LexicalIndexUpgradeIT verify
cd ../..
services/agent-runtime/.venv/bin/python -m pytest \
  services/agent-runtime/tests/test_execution.py \
  services/agent-runtime/tests/test_conversations.py -q
python3 -m unittest discover -s evaluation/tests -q
python3 -m evaluation validate --dataset evaluation/datasets/core-v1
python3 -m evaluation.advanced_rag --model-dir "$TOOLS/e5-model" \
  --output /tmp/eaap-017-reproduction
npm --prefix apps/web run lint
npm --prefix apps/web test -- --run src/tests/features.test.tsx
npm --prefix apps/web run build
services/agent-runtime/.venv/bin/ruff check evaluation/advanced_rag.py evaluation/tests/test_advanced_rag.py
services/agent-runtime/.venv/bin/ruff format --check evaluation/advanced_rag.py evaluation/tests/test_advanced_rag.py
python3 -m deploy.scripts.check
git diff --check
```

Observed results on 2026-12-12:

| Validation | Actual result |
| --- | --- |
| First focused Java verify (ranking/domain + ingestion/execution/conversation) | 18 unit + 54 PostgreSQL/HTTP integration tests passed, zero skips. |
| Final retrieval/upgrade verify after additional security cases | 18 unit + 22 integration tests passed (21 ingestion/security + 1 V11→V12 row-preservation). |
| Existing schema-upgrade/isolation tests | 49 passed (34 authentication + 1 tenant upgrade + 14 persistence isolation), zero skips. |
| Focused Python execution/conversation tests | 48 passed; mocked model boundary, no provider calls. |
| Evaluation unit tests | 52 passed, including binary nDCG and identity/bounds negatives. |
| core-v1 validation | Passed; unchanged dataset hash above. |
| Final four-mode benchmark | COMPLETE; 192 queries, 22 extra security/resource observations, no paid or generation calls; disposable project cleaned up. |
| Web feature tests | 32 passed, including hybrid options, measured metadata and hostile text escaping. |
| Frontend lint/typecheck/production build | Passed. |
| Deployment schema-compatibility unit tests | 19 passed; V12 archives accepted and unknown V13 still rejected. |
| Ruff checks/format | Changed Python files passed. |
| Source/secret gates and git whitespace review | Passed. |

A direct Failsafe invocation initially exercised stale compiled migration-count
assertions (10 versus 11 and 3 versus 4). Recompiling with the command below
ran the updated exact-count assertions: all 49 passed, with no disabled checks.

The exact schema check command, from `services/control-plane`, is:

```sh
./mvnw -o -B -ntp -Dmaven.repo.local="$TOOLS/m2" \
  -Dit.test=AuthenticationIT,TenantDiscoveryUpgradeIT,PersistenceIsolationIT \
  test-compile failsafe:integration-test failsafe:verify
```

Also ran `python3 -m unittest discover -s deploy/tests -q`. No dependencies were
added or changed; source/credential checks passed. No new live vulnerability
advisory scan was performed; historical dependency acceptance is not a current
security attestation. Full deployment recovery rehearsal was skipped as requested.


Skipped as explicitly requested: Electron, Playwright/Chromium acceptance, full
synthetic UI pilot, deployment rehearsals, unrelated full suites and real
Gemini/OpenAI calls. No full neural benchmark because no reviewed local model.

## Synthetic demonstration

The benchmark above is the complete reproducible demonstration: it provisions the
accepted synthetic multilingual TXT/PDF fixtures through actual upload/ingestion
APIs, runs real local E5 and PostgreSQL retrieval, checks original source identity,
and records every ranked passage for each strategy. Inspect a single real result:

```sh
python3 - <<'PY'
import json
r = json.load(open('/tmp/eaap-017-reproduction/results.json'))
for name, config in r['configurations'].items():
    case = config['cases'][0]
    print(name, case['caseId'], case['ranked'], case['latencyMs'])
    for passage in case['retrieved'][:2]:
        print(passage['filename'], passage['documentId'], passage['chunkId'], passage['sourcePage'])
PY
```

In the existing Knowledge Search screen choose Dense, Lexical or Hybrid; Hybrid
can enable deterministic token coverage. Results show original filename, page
when present, document/chunk UUID, ranking score, measured search time, candidate
count and actual reranking status. No redesigned console or fabricated screenshot.

## G. Git evidence

Branch: `feat/eaap-017-advanced-rag`, based on checkpoint `ca1b1f4`.
Remote: `https://github.com/HamzaElmansouri-Pr/Enterprise-AI-Agent-Platform.git`.
The PR targets `feat/eaap-016-local-ollama`, isolating EAAP-017 from unmerged PR #19.
Commit/PR evidence is supplied in the final delivery response and GitHub branch.
No merge is authorized or performed.

## H. Deviations

Neural reranking explicitly deferred under the task's allowed fallback. No chunking
change without evidence, no reindex job because the forward expression index covers
existing text, and no external search service. No other deviations.

## I. Known limitations

Small synthetic document-level benchmark, provisional Darija labels, multilingual
translations co-located within sources, single-host warm-cache measurements and
no statistically supported general quality claim. Lexical retrieval has no stemming,
stopwords, accent folding, Arabic morphology or transliteration. Coverage reranking
can prioritize shared question words and worsen semantic rank. Dense remains the
default. Existing chunk overlap and embedding tail truncation remain. Neural
reranking and real Gemini inference remain unverified. Process-local admission is
not a distributed rate limiter. PostgreSQL exact dense search retains the bounded
initial corpus scale. No production rollout or GUI acceptance is claimed.

## J. Review notes

Independent architect/security review is required. Review V12 writer-lock window,
rank tradeoffs and opt-in execution mode before enabling outside development.
Review and accept PR #19 independently before retargeting this stacked PR to master.
Stop after EAAP-017; no EAAP-018 work is included.
