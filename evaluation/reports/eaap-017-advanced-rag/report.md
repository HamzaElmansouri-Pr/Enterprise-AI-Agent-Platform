# EAAP-017 four-mode retrieval comparison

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

[Raw results and source manifest](results.json).

Methodology, limits and reproduction: [EAAP-017](../../../docs/tasks/EAAP-017.md).
