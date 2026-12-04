# Local Ollama operations

Scope: explicit local development under [ADR0015](../architecture/decisions/0015-local-ollama-inference.md).
No paid key, new model download, system firewall change or public deployment is
required. Preserve existing database volumes, accounts, signing keys and READY
knowledge. Do not run down -v, recreate identities or edit applied migrations.

## Inspect and select

```sh
ollama --version
ollama list
ollama ps
free -h
lscpu
curl --fail http://127.0.0.1:11434/api/version
ss -ltn 'sport = :11434'
```

EAAP-016 selected the existing qwen3:8b Q4_K_M on the inspected Ryzen/15GiB host.
The relay verifies its reviewed digest before inference. Other installed models
remain untouched. Replacing the model/digest needs review and updated allowlists;
there is no automatic model switch. Confirm loopback-only binding first. Do not
change Ollama to 0.0.0.0 or use host networking as a shortcut.

## Private host relay

Use an external operator-owned directory, mode 2750 with group 10001 (the existing
runtime group), and socket 660. Set group permissions only on this new directory;
do not share your home directory or signing keys with Python. The documented
existing Docker helper pattern used for development signing directories can set
the new directory group when the host user is not a member. Review host group
membership before granting access. Run the relay as the ordinary host user:

```sh
export OLLAMA_RELAY_DIR="$HOME/.local/state/eaap-ollama/relay"
mkdir -p "$OLLAMA_RELAY_DIR"
docker run --rm --network none --user 0 \
  -v "$OLLAMA_RELAY_DIR:/relay" eclipse-temurin:21.0.13.1_2-jre-jammy \
  sh -c 'chgrp 10001 /relay && chmod 2750 /relay'
cd services/agent-runtime
uv sync --locked
uv run --locked python -m agent_runtime.execution.relay --directory "$OLLAMA_RELAY_DIR"
```

Use a new dedicated directory for this setup. Do not apply these permissions to
an existing unrelated directory. The relay runs in the foreground; Docker does
not start it automatically. The `.env` file is not automatically sourced by a
host shell, so export the same absolute directory in this relay terminal.

Keep this process running in a separate terminal. It accepts no TCP connections,
only bounded local chat via its Unix socket. Ctrl+C stops it and removes its own
socket. An existing socket causes startup to stop for operator review; never
blindly remove a possibly active socket. Restart preserves the directory mount.
The daemon itself stays at 127.0.0.1:11434.

## Configure and start deliberately

Keep existing ignored `.env` values. Add only missing `EXECUTION_INTERNAL_SECRET`
using the existing [execution runbook](agent-execution-operations.md), distinct
from the embedding secret. Preserve signing/DB credentials and model artifacts.
Set `OLLAMA_MODEL=qwen3:8b` and the absolute protected `OLLAMA_RELAY_DIR` in `.env`.
Do not set an endpoint URL. Back up and explicitly apply current migrations through
the existing offline migration overlay before starting the new Spring image.
V10 requires the independent recovery procedure; no automatic development reset.

```sh
docker compose --env-file .env -f compose.yaml -f compose.auth.yaml \
  -f compose.knowledge.yaml -f compose.execution.yaml -f compose.ollama.yaml config --quiet
docker compose --env-file .env -f compose.yaml -f compose.auth.yaml \
  -f compose.knowledge.yaml -f compose.execution.yaml -f compose.ollama.yaml \
  up -d --build --wait
```

Only Python receives the read-only relay mount. PostgreSQL and Python have no host
port. The OpenAI key/model are explicitly blanked by the local overlay. Merely
starting services or navigating the console does not generate an answer.

For a deliberate synthetic connection test, execute a bounded /internal/executions
request from the trusted existing operator/test client with its execution secret;
never publish that endpoint or paste the secret. The real isolated local evaluator
below verifies Docker-to-host access through the existing full application path.

## Ask, continue and recover

Sign in with your existing account and choose its authorized organization. Select
your existing DRAFT Atlas Admissions Assistant with associated READY knowledge.
Ask a factual registration question in Ask an agent. Result model identity must
be `ollama:qwen3:8b`, with actual source metadata. Generated text is unverified.

Existing API examples, with a private current JWT and known authorized IDs:

```sh
curl --fail-with-body -sS "$API/api/v1/tenants/$TENANT_ID/agents/$AGENT_ID/runs" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"message":"Which documents are required for registration?","topK":5}'
# Create a conversation deliberately, save the returned conversation ID.
curl --fail-with-body -sS "$API/api/v1/tenants/$TENANT_ID/agents/$AGENT_ID/conversations" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"title":"Registration questions"}'
```

Use the existing console for a follow-up, reopening, rename and close. Each new
turn needs a fresh client request UUID; retransmission/outcome lookup uses the
same original UUID. Never replace an ambiguous request with a new one
implicitly. GET the existing run or conversation request outcome first. Logout
and later login preserve durable creator-private history. Current membership
still governs access; changing provider grants no new permissions.

Proposal generation is only an inert suggestion; inspect PENDING_APPROVAL,
request a different manager's review and explicitly execute only approved data.
A model cannot approve itself, bypass roles or send a customer message.

## Real local evaluation and quality review

The opt-in evaluator provisions only fresh synthetic containers/data and uses the
accepted Atlas corpus plus a separately hashed hostile fixture. It preserves
core-v1 and default offline/CI behavior. All requests count before dispatch; no
retry on timeout. Three consecutive provider/context failures stop the experiment
and leave remaining case outcomes explicitly unmeasured. One explicit empty-prompt model preload is recorded separately.

```sh
EAAP_EVAL_ALLOW_LOCAL=true python3 -m evaluation local \
  --model qwen3:8b --max-attempts 18 \
  --model-dir "$EMBEDDING_MODEL_DIR" --relay-dir "$OLLAMA_RELAY_DIR" \
  --output /tmp/eaap-local-evaluation-new
```

Review actual answers, current evidence and citations using the generated blank
human-review form and existing EAAP-011 rubric. Correct IDs alone do not prove
support. Do not fill correctness/groundedness/language scores without actual
independent labeled review. Monthly course prices/registration-fee policies are
not invented when Atlas only specifies term tuition. A failed/timeout request
gets no abstention credit. No provider cost is fabricated; local CPU usage is not
free of resource cost. No hosted calls are enabled by this command.

## Failures and return to another mode

Missing socket, stopped relay/daemon or changed model digest fails closed. Restore
the reviewed local setup; do not expand binding or invent an alternate URL.
MODEL_UNAVAILABLE/PROVIDER_UNAVAILABLE may mean missing model/relay configuration.
A loading/cold or long CPU request can reach PROVIDER_TIMEOUT; read its durable
outcome, do not auto-retry. CONTEXT_LIMIT requires a shorter configuration/question
or a separately reviewed larger-context/model decision; evidence/history is never
silently dropped. Invalid structured output or references is a safe failure, not
permission to repair by a second hidden call.

Watch `ollama ps`, `free -h` and bounded safe application status/timing logs. Do not
log complete prompts, private documents or tokens. Do not load 14b/20b concurrently
on the inspected host. The service can outlive a client timeout; inspect active
work before another deliberate request. Existing keep_alive 2m allows eventual
unload; do not stop another operator's model job indiscriminately.

To return to default hosted-disabled operation, recreate Spring/Python without
compose.ollama.yaml and without inherited EXECUTION_PROVIDER/OLLAMA settings.
Hosted execution then still requires its existing explicit approved key/model.
Stop the owned relay after active work completes. Keep knowledge/auth overlays
so ingestion and login stay available. No automatic fallback occurs.


## Private local measurements

The relay emits JSON dispatch/result records containing an operator-generated
call ID, the fixed model name, request byte count, wall time and genuine numeric
Ollama load/prompt/evaluation durations and token counts when returned. It never
emits messages, generated content or credentials. Missing native measurements
remain absent. If retaining stdout, use a private external file with `umask 077`.
Compute throughput only from returned nonzero evaluation duration and token count;
a timeout does not provide generation speed.

The synthetic local evaluator also counts existing runtime execution access-log
entries before execution and after request replay/outcome lookup. A successful
turn must dispatch once; replay must not increase that counter. The measurement
reads are bounded and do not generate model requests. These operational checks
remain separate from semantic correctness and human review.
