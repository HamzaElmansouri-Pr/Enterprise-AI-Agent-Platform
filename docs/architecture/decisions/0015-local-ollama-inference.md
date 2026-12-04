# ADR 0015 — Explicit bounded local Ollama inference

Status: historical investigation, superseded as the delivery direction by
[ADR 0016](0016-tenant-gemini-credentials.md) under the operator instruction of
2026-11-28. Existing uncommitted implementation is preserved; local acceptance was
not achieved and no smaller model download was authorized.

## Provider and authorization boundaries

Default `EXECUTION_PROVIDER=openai` retains the accepted adapter and exact hosted
snapshot, requiring its existing explicit key/model configuration. Selecting
`ollama` requires the reviewed installed `OLLAMA_MODEL=qwen3:8b`. Unknown selection
fails closed; there is no fallback, browser model selector or arbitrary URL.
The initial local model was selected after inspecting the actual 15 GiB Ryzen
laptop and its installed inventory, not as a universal hardware recommendation.
Its reviewed digest is
`500a1f067a9f782620b40bee6f7b0c89e17ae61f686b92c24933e4ca4b2b8b41`.

Both adapters use the existing answer/proposal interfaces and shared LangGraph
nodes. Spring retains JWT, enabled account/current membership, agent and creator
checks, authorized E5/pgvector retrieval, quotas, request identities, durable
results and citation mapping. Python/LLM have no customer JWT, database, filesystem
retrieval, business-action or approval capability. Proposal output is inert data;
a different authorized manager must still approve, followed by explicit execution.

## Native transport and host boundary

Native POST /api/chat uses a Pydantic JSON schema, stream=false, think=false,
explicit CPU/context/output limits and no retry. The runtime connects only to
`/run/eaap-ollama/ollama.sock` using HTTPX UDS transport, trust_env=false and no
redirects. No network URL is configurable or accepted from customer/model input.
A separately started host process accepts that private Unix socket and forwards
only bounded POST /api/chat to existing 127.0.0.1:11434. It validates the fixed
model, digest inventory, options and request framing. Pull/delete/admin/other
routes are rejected. It never forwards paths supplied by documents or models.

The operator-owned directory has mode 2750/group 10001 and socket 660. Only Python
mounts it, read-only; web, Spring and PostgreSQL have no relay mount. Ollama remains
loopback-only. No host-gateway mapping, host networking, new daemon, published
Python port, TCP relay or firewall change is introduced. The host user, Docker
administrator and runtime container remain trusted; this is not protection
against their compromise. The relay grants bounded inference, not arbitrary host
network access. It cannot cancel already-running Ollama work with certainty.

This is local development only. Pilot Compose/HTTPS isolation does not acquire a
host model mount. Attaching a real deployment to a local service requires separate
review. Local synthetic evaluation retains an internal Docker network and mounts
only the explicitly chosen private relay directory.

## Budgets and output handling

Context 8192, CPU 4 threads, num_gpu=0, temperature 0, output 128 by default (1–256
allowed), keep_alive 2m. One shared Python execution/proposal slot in local mode;
the host relay independently admits only one active request. Spring's process
admission, daily 20 quota and durable request replay remain unchanged. No waiting
model queue or automatic second generation/JSON repair is added.

The local adapter rejects serialized messages+schema above 6000 UTF-8 bytes before
dispatch. This conservative byte-fallback token bound leaves over 1900 context
positions for template/framing/output. Existing larger graph/history caps remain
maximums, not promises that every provider can accept every maximum-sized request.
Local excess fails CONTEXT_LIMIT without truncating evidence/history. Ollama may
also enforce context internally; actual prompt counts are recorded when available.

Provider deadline≤40s, graph 45s, Spring 50s remain unchanged. Cold loading and long
answers can time out on this CPU. An explicit operator empty-prompt preload is
recorded separately in experiments; no hidden preload/retry occurs in API calls.
The host daemon's RAM is outside Python's container cap; this is not a hard
host-memory guarantee. Do not load the larger installed models concurrently.
E5 remains the same local 384-dimensional model with its existing bounded worker.

Responses are capped at 64 KiB. Duplicate fields, incomplete/length stop, unexpected
model, tool calls/thinking output and invalid Pydantic schema fail closed. Shared
source validation rejects unknown IDs and empty citations cannot become grounded
success. Actual prompt_eval_count/eval_count map to nullable usage; no price or
missing usage is invented. Valid JSON/citation identity does not prove factual
support or multilingual quality. Human review remains separate.

## Persistence and compatibility

Honest local identity is `ollama:qwen3:8b`. Spring transport requires the configured
identity, application validation allows only the two reviewed identities, and
forward V10 expands only the agent_runs model CHECK. V1–V9 are unchanged; no row,
RLS policy, table, tenant/user identity or replay key is rewritten. DDL takes a
short metadata/validation lock; apply offline after backup and review. Recovery
accepts reviewed 8/9/10 archives and requires current 10 before app startup. Existing
hosted data remains valid. Independent restore and local positive/negative
persistence tests are required. No rollback edits or Flyway repair.

Official native [chat contract](https://docs.ollama.com/api/chat) and
[structured output documentation](https://docs.ollama.com/capabilities/structured-outputs)
were checked on 2026-11-27; actual installed 0.34.4 behavior is tested separately.
