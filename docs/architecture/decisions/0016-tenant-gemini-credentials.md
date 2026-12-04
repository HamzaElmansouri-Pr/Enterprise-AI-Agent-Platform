# ADR 0016 — Tenant Gemini credentials

Status: model and credential ownership approved by the operator on 2026-11-28;
implementation and release acceptance pending independent review.

The operator replaced EAAP-016 local inference with the hosted
`gemini-3.1-flash-lite` model and approved tenant-specific encrypted credentials
managed by OWNER/ADMIN. The earlier [Ollama investigation](0015-local-ollama-inference.md)
and its failure evidence are preserved; no additional local model is downloaded.

Spring owns membership checks, credential management and decryption. PostgreSQL
stores AES-256-GCM ciphertext with a fresh 96-bit nonce, authenticated against the
tenant, provider, exact model and encryption version. The 256-bit master key is an
operator-managed file outside the database, repository and images, mounted read-only
only into Spring. A database backup cannot decrypt credentials without that file.
Missing or invalid master keys fail closed; no automatic replacement is generated
by the application. Master-key rotation requires a reviewed re-encryption procedure;
changing the file alone cannot rotate existing ciphertext.

The tenant settings endpoint accepts replacement keys and returns configuration
metadata only. OWNER/ADMIN may configure or remove a key; MEMBER cannot inspect or
manage these settings. Authorized members may use their tenant's configured key
through existing execution permissions. FORCE RLS supplements application checks.
Keys never enter model messages, graph state, run/conversation records, frontend
storage, URLs or logs. Spring passes the decrypted key in a private authenticated
runtime header for that request; Python creates a per-request provider object.

The existing HTTPX dependency calls only Google's fixed HTTPS generateContent
endpoint, with no redirects, proxy inheritance, provider fallback, retries or tools.
The model is fixed, structured output is independently validated in Python and
Spring, and actual available usage counts are retained. Provider/graph/Spring
limits remain at most 40/45/50 seconds; the default hosted timeout is 30 seconds
and output limit 800 tokens. Existing quotas, concurrency, citation checks,
creator privacy, replay and separate-manager approval/execution remain enforced.
Saving credentials performs no hosted request. Deliberate agent requests send
context to Google and may incur charges. Deterministic tests never require paid
calls. Hosted pilot egress/configuration is not broadened by this development
configuration; production enablement requires its existing review.

References: [model](https://aistudio.google.com/docs/models/gemini-3.1-flash-lite),
[structured outputs](https://aistudio.google.com/docs/structured-output),
[generateContent](https://aistudio.google.com/api-reference/generate-content).
