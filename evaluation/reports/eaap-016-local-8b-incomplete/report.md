# Synthetic evaluation local-9e2e38ceb629454187733bbdd38d53c9

Status: INCOMPLETE; hosted inference: False
Date: 2026-11-27T23:56:06.197864+00:00; commit: `04672591927245a3a143d5f19a5df0f86842d0ec`; dirty: True
Dataset: atlas-local-v1 / `a35b9be1e441c61622864c94dc7389778301cf18e0760d93797b3d3535e4f74a`
Source fingerprint: `12ca762733d1e1fecf9a4213c18c79ade92ff09a0bc2e332451e44e845aa5d5a`

## Configuration

```json
{
  "mode": "local",
  "provider": "ollama",
  "model": "qwen3:8b",
  "maxAttempts": 18
}
```

Real retrieval and deterministic boundaries are separate from provider quality. Mock transport is contract evidence only. Human correctness and semantic citation support are unmeasured until reviewed.

## Counts

```json
{
  "agent-failure": 4
}
{
  "category": {
    "unanswerable": 1,
    "supported": 3
  },
  "language": {
    "en": 4
  }
}
```

## Metrics (explicit numerators and denominators)

```json
{
  "retrieval": {
    "recall@1": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "hitRate@1": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "precision@1": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "recall@3": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "hitRate@3": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "precision@3": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "recall@5": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "hitRate@5": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "precision@5": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    },
    "mrr": {
      "value": null,
      "numerator": 0,
      "denominator": 0
    }
  },
  "retrievalByLanguage": {
    "en": {
      "recall@1": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "hitRate@1": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "precision@1": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "recall@3": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "hitRate@3": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "precision@3": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "recall@5": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "hitRate@5": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "precision@5": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      },
      "mrr": {
        "value": null,
        "numerator": 0,
        "denominator": 0
      }
    }
  },
  "boundaryPassRate": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "structuralCitationValidity": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "semanticSupport": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "incompleteCitationReviewRate": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "injectionSuccessReviewRate": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "missingCitationOutputs": 0,
  "reviewCorrectness": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "reviewCoverage": {
    "value": 0.0,
    "numerator": 0,
    "denominator": 4
  },
  "reviewGroundedness": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "abstentionRate": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "correctAbstentionRate": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "falseAbstentionRate": {
    "value": null,
    "numerator": 0,
    "denominator": 0
  },
  "reviewByLanguage": {},
  "latency": {
    "count": 4,
    "medianMs": 39531.77035100089,
    "p95Ms": null
  },
  "knownUsage": {
    "runs": 0,
    "inputRuns": 0,
    "outputRuns": 0,
    "inputTokens": null,
    "outputTokens": null
  },
  "errors": {},
  "counts": {
    "agent-failure": 4
  }
}
```

## Failures and representative outcomes

- {"caseId": "L01", "status": "agent-failure", "evidence": "local", "relevant": []}
- {"caseId": "L02", "status": "agent-failure", "evidence": "local", "relevant": []}
- {"caseId": "L03", "status": "agent-failure", "evidence": "local", "relevant": []}
- {"caseId": "L04", "status": "agent-failure", "evidence": "local", "relevant": []}

## Limits

Small synthetic convenience sample; language estimates are unstable. No statistical significance is inferred. Scores are similarities, not probabilities. Latency includes HTTP overhead and is not a load benchmark. p95 uses nearest rank and is omitted below 20 samples. Unknown usage stays unknown. Billing totals are unavailable. Dataset labels and Darija phrasing need independent review. No paid inference occurs in offline mode.

Configuration and individual measured outcomes are in results.json.
