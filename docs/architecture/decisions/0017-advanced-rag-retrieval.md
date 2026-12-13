# ADR 0017 — Bounded PostgreSQL hybrid retrieval

Status: implements the approved EAAP-017 task; pending independent review.
Stacked on unmerged EAAP-016 checkpoint `ca1b1f4`; no framework upgrade.

Keep Spring authorization, tenant transactions, PostgreSQL FORCE RLS, exact E5
cosine retrieval and original citations. Add PostgreSQL `simple` full-text OR
retrieval with a GIN expression index through V12. This uses existing PostgreSQL,
without another service, model, dependency or document transmission. Tokenization
handles multiple scripts but supplies no stemming, Arabic normalization, Darija
transliteration or linguistic quality guarantee. At most 64 distinct normalized
query lexemes (ordered deterministically) participate. All SQL inputs are bound;
quoted lexemes are constructed by PostgreSQL from its tokenizer, not query syntax.

The API accepts optional `mode: DENSE|LEXICAL|HYBRID` and `rerank: boolean`.
Omitted mode remains DENSE; reranking defaults off and is allowed only for HYBRID.
The existing `results` structure is preserved. Additional response fields describe
mode, reranking status, candidate count and server latency. Existing callers that
read `results` continue working. Scores retain their strategy-specific semantics.

Each hybrid component selects at most 30 authorized passages, under the same tenant
transaction and agent lifecycle lock. RRF sums `1/(60+rank)` per chunk; duplicates
receive one contribution per list. Ties use document and chunk UUID strings. At
most 60 candidates survive fusion; at most 10 passages are returned. Existing
dense SQL ordering and cosine scores remain unchanged. Lexical ties preserve the
existing document/ordinal/chunk order. Four nonblocking process-local admissions
bound searches; excess returns 503. Embedding, JDBC and tenant deadlines remain.
Membership is checked again after embedding before opening the final transaction.
No membership cache or connection held during inference is introduced.

`PassageReranker` has a deterministic unique query-token coverage implementation.
It sorts the fused set by coverage, retaining fused rank for ties and the original
RRF score and source fields. This is explicitly not neural reranking. At most 60
passages of 1200 code points plus a 1000-code-point query are processed, within the
existing 768 MiB service cap. A 50 ms elapsed budget discards slow reranking and
returns fused candidates with `FALLBACK_TIMEOUT`; this is a bounded CPU operation,
not an interruptible external-service deadline. Disabled is `DISABLED`; applied
is `DETERMINISTIC_COVERAGE`. No retry, cache, thread pool or model download.

No reviewed local neural reranker artifact exists in the configured model assets.
The installed E5 encoder is not a cross-encoder; existing Python dependencies do
not establish a reviewed reranker model. Host has about 15 GiB RAM with about
7 GiB available at discovery; existing services retain their caps. Neural
reranking is deferred rather than fetching an unapproved artifact.

Internal execution/conversation retrieval can opt into improved results through
`KNOWLEDGE_EXECUTION_RETRIEVAL_MODE=HYBRID` (or LEXICAL); default remains DENSE.
The Spring-to-LangGraph passage contract and independent Python/Spring citation
validation do not change. No client-selected authorization, tool permission or
source identity is delegated to ranking or an LLM.

V12 only creates an expression index over existing text; it rewrites no documents,
chunks, vectors, pages or IDs. No reingestion/reindex dispatcher is needed. Index
DDL is transactional, with a 5-second lock acquisition timeout. It blocks writers
while building; operators must schedule a maintenance window and back up first.
Failure rolls back and can be retried normally; do not repair accepted migration
history. Runtime gets no new grants or RLS exemptions. Recovery from an accepted
migration defect requires a forward migration. Current per-tenant corpus bounds
are 20 documents × 256 chunks. Larger production indexes need separately reviewed
online rollout work.

Current 800-code-point page-local chunking, boundary preference after 500 and
120-code-point overlap remain unchanged. Heading/section semantics, tokenizer-tail
loss and duplicate overlapping passages are known limitations. Document-level
labels do not justify changing chunk identity or claiming better chunk relevance.

See [EAAP-017 evidence and reproduction](../../tasks/EAAP-017.md).
