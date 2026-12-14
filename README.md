# Enterprise AI Agent Platform

An AI engineering portfolio workbench demonstrating **evidence-based RAG,
bounded LangGraph orchestration and human-approved tool execution**.
Built to make the architecture, controls and measurable limitations visible.
This is a portfolio showcase, not a production enterprise SaaS.

![EAAP dashboard — live authorized records alongside labeled offline evidence](docs/images/dashboard.png)

## Capabilities

- **RAG with evidence:** local multilingual E5 embeddings, pgvector, lexical/hybrid
  retrieval, citations and a reproducible retrieval benchmark.
- **Structured tools:** a small typed registry with `knowledge.search`,
  `utility.calculate` and one existing internal follow-up action.
- **Human approval:** independent manager review, payload digest binding and
  idempotent execution through Spring's existing Tool Gateway.
- **LangGraph orchestration:** Researcher → Analyst → Reviewer with explicit
  state, bounded revision and an inspectable execution timeline.
- **Visual workflows:** edit and save a three-role layout locally, then execute
  the existing fixed graph; presentation settings never authorize actions.
- **Security boundaries:** authenticated tenant membership, application-owned
  authorization, PostgreSQL RLS, private conversations and bounded execution.

**Simulation boundary:** multi-agent specialist responses and the three-tool plan
are deterministic simulations. Retrieval, arithmetic, authorization, approval and
internal task execution are real. Citation PASS checks source IDs, not truth.
Real-model quality and production operations remain unverified.

## Running application gallery

Actual 1440px browser captures from the synthetic local tenant; no mocked HTTP
responses or paid model calls. The dashboard marks live API records, a bundled
recorded demo session and offline benchmark results separately.

| Agent configurations | Cited knowledge retrieval |
| --- | --- |
| ![Four synthetic agent configurations](docs/images/agents.png) | ![Real dense retrieval over synthetic admission documents](docs/images/knowledge-rag.png) |
| Approved tool execution | Deterministic multi-agent workflow |
| ![Three real tools and an independently approved follow-up task](docs/images/tool-calling.png) | ![Researcher, Analyst, Reviewer and cited answer](docs/images/multi-agent.png) |

<details>
<summary>Visual workflow builder — saved layout and completed graph</summary>

![Three-role visual workflow with actual fixed-graph execution](docs/images/workflow-builder.png)

</details>

## Architecture

```mermaid
flowchart LR
    UI[React / TypeScript console] --> CP[Spring control plane]
    CP --> DB[(PostgreSQL + pgvector / tenant RLS)]
    CP --> RT[FastAPI + LangGraph runtime]
    RT --> TG[Spring Tool Gateway]
    TG --> AP[Independent human approval]
    AP --> TASK[Idempotent internal follow-up task]
    RT --> E5[Local E5 embeddings]
    RT --> MODEL[Controlled model provider / optional]
```

Spring owns authorization, persistence and state-changing actions. Python owns
bounded graph execution and provider adapters. The browser never makes security
decisions or receives internal service secrets. See the
[architecture records](docs/architecture/decisions/) and
[security standards](docs/engineering/).

## Stack and structure

- Java 21, Spring Boot 4.2.0 / Spring Framework 7.1.0, Maven 3.9.11 via Maven Wrapper 3.3.4.
- Python 3.12, FastAPI 0.165.0, LangGraph 1.2.24, uv 0.13.9.
- React 19.3.1, TypeScript 6.0.3, Vite 8.3.8, Node 22, npm.
- PostgreSQL 17 with pgvector 0.8.7, Docker Compose, GitHub Actions.

```text
apps/web/                     React + TypeScript application
services/control-plane/       Spring Boot application and security configuration
services/agent-runtime/       FastAPI entry point, routes, settings, and tests
infrastructure/docker/        Container versions and development operations
docs/architecture/            Logical boundaries and architecture records
docs/engineering/             Coding, security, testing, and Git standards
docs/tasks/                   Task inventory and delivery evidence
.github/workflows/ci.yaml     Independent Java, Python, and frontend checks
compose.yaml                  Four-service development environment
```

Follow [AGENTS.md](AGENTS.md), the [architecture foundation](docs/architecture/README.md), [EAAP-001 notes](docs/tasks/EAAP-001.md), and [database operations](docs/engineering/database-operations.md). Exact direct dependencies are pinned in `pom.xml` and `pyproject.toml`/`package.json`; Python and npm transitive resolutions are committed in `uv.lock` and `package-lock.json`. Java dependencies/plugins use Spring Boot's pinned parent management, including JPA, Flyway 11.7.2, PostgreSQL JDBC 42.7.12, and Testcontainers 1.21.4; Maven has no native npm-style lockfile. EAAP-012 pins focused managed security overrides for Jackson 2.21.7, Tomcat 10.1.59, JDBC 42.7.12 and Log4j2 2.25.5; see the operational threat model for advisory scope and remaining Spring support decisions.

## Quick start

With Docker Engine, the modern Compose plugin, and Buildx installed, verify:

```sh
docker info
docker compose version
docker buildx version
```

Legacy `docker-compose` v1 does not support this workflow. If `docker compose` or `docker buildx` is missing, follow Docker's [Compose plugin installation](https://docs.docker.com/compose/install/linux/) and [Buildx installation](https://github.com/docker/buildx#installing) instructions. User-local Linux plugin binaries belong in `~/.docker/cli-plugins/`, must be executable, and should be verified against release checksums. Manual installations require explicit updates.

For the baseline stack, run from the repository root:

```sh
./dev.sh up
```

This prepares an ignored, owner-readable `.env`, filling missing or blank database passwords with random distinct values, starts PostgreSQL, builds Java, provisions the dedicated database roles, applies Flyway migrations in a temporary offline container, and starts all four services. Existing nonempty `.env` values and database data are preserved. On subsequent runs, operator provisioning synchronizes dedicated role passwords with `.env`; the regular HTTP service still receives only runtime credentials and never performs migrations. Run the script only against this project's dedicated local development database.

Database connection settings live in `.env`: `DB_HOST=postgres`, `DB_PORT=5432`, `POSTGRES_DB=eaap_dev`, and `DB_PASSWORD` for the fixed `eaap_runtime` role. PostgreSQL runs as a service in the same Compose project with persistent storage and no host port. The other three passwords serve separate provisioning, migration and identity-operator boundaries.

Open the frontend at http://127.0.0.1:4173 and Java health at http://127.0.0.1:8080/actuator/health. Use `./dev.sh logs` for bounded logs and `./dev.sh down` to stop while preserving database data. `./dev.sh init` only prepares `.env`. After startup, `./dev.sh bootstrap` interactively creates the first tenant/owner using a hidden password prompt and the offline operator profile. Signing keys and an initial owner are configured separately through [authentication operations](docs/engineering/authentication-operations.md); login remains disabled until signing keys are supplied.

Knowledge processing is opt-in: prepare the pinned local model and internal secret, then use `compose.knowledge.yaml` together with signing configuration. Follow the [exact knowledge setup commands](docs/engineering/knowledge-operations.md); baseline startup keeps the worker disabled.

## Optional synthetic showcase

First enable authentication, local E5 knowledge processing and internal execution:
follow [authentication setup](docs/engineering/authentication-operations.md),
[knowledge setup](docs/engineering/knowledge-operations.md) and
[execution setup](docs/engineering/agent-execution-operations.md). No paid provider key
is needed for the seed or deterministic demos. Keep signing keys and internal
secrets outside source control. Start the configured stack:

```sh
docker compose -f compose.yaml -f compose.auth.yaml -f compose.knowledge.yaml \
  -f compose.execution.yaml up -d --build --wait
# Install the existing pinned Python development environment once:
(cd services/agent-runtime && uv sync --locked)
# Explicit opt-in; refuses non-loopback targets:
services/agent-runtime/.venv/bin/python -m showcase.seed --allow-local-demo --write-snapshot
# Repeat the same command: record identities and counts must remain unchanged.
```

This creates **EAAP Showcase v1 · synthetic**, four agents (Admissions Assistant,
Researcher, Analyst, Reviewer), three admission documents, nine knowledge
associations, two proposals and one approved task. The Reviewer has no knowledge:
its durable example run fails with `INSUFFICIENT_KNOWLEDGE` before model dispatch.
The successful example is the approved deterministic tool execution, not a fake
successful LLM run. Workflow results remain transient; the dashboard bundles an
explicitly labeled capture of actual operation timestamps and durations.

Generated owner/reviewer login details and stable record IDs are in the
owner-readable file `~/.local/state/eaap-showcase/v1.json`, outside the repository.
Use its `ownerEmail`/`ownerPassword` to sign in and choose the synthetic organization.
Never publish that file. No credentials appear in the screenshots.

Reruns reuse the dedicated demo tenant and verify stable record counts. Avoid
manual record creation in that tenant while checking idempotency. For a fresh
fixture use `--instance v2`; this creates a separate tenant and preserves existing
data. There is intentionally no destructive database reset command. Do not run
this optional operator command against a shared or production environment.

To recapture the gallery with an already installed Playwright environment:

```sh
# In a separate terminal; Node 22 and npm ci in apps/web are prerequisites:
npm --prefix apps/web run dev -- --host 127.0.0.1 --port 5173 --strictPort
# Set EAAP_PLAYWRIGHT_PACKAGE to the absolute package.json containing
# @playwright/test and install its Chromium browser if not already available.
node showcase/capture.mjs
```

The default Playwright package path matches this workspace's existing EAAP-015
browser installation. The capture uses actual UI requests and replays the seeded
approved proposal, so it does not create another task.

## Reproduce the demos

1. **Knowledge search:** select Admissions Assistant; search “admission requirements
   registration” in Dense mode. Inspect original document/chunk citations.
2. **Three-tool demo:** select the same agent and use “admission registration”.
   Enter `proof.proposalId` from the protected seed file to replay the existing
   approval. Result: **250 MAD × 3 = 750 MAD**, same task identity.
   To demonstrate a new approval, prepare a new proposal and ask the synthetic
   reviewer account to approve it in a separate browser session before execution.
3. **Multi-Agent Demo:** run the default admissions question. Inspect each role,
   Reviewer PASS, cited answer and bounded revision timeline.
4. **Workflow Builder:** move a role, save, reset and load the local layout; select
   Admissions Assistant and run. The fixed LangGraph executes and three nodes turn
   green. Layout changes do not change the execution topology.

## Retrieval benchmark

[EAAP-017 report](evaluation/reports/eaap-017-advanced-rag/report.md) uses 48 synthetic
queries (44 labeled), local E5 and PostgreSQL. Published MRR: dense **0.890**,
lexical **0.760**, hybrid **0.859**, hybrid with coverage reranking **0.866**.
Hybrid did not improve aggregate MRR; dense remains the default. This corpus does
not establish general retrieval quality or live-model answer quality. Dashboard
bars reproduce these results; they are not current tenant telemetry.

See [evaluation runners](evaluation/), the
[EAAP-021 delivery report](docs/tasks/EAAP-021.md) and
[browser evidence](docs/tasks/evidence/eaap021/browser.json).

## Validation and maturity

```sh
npm --prefix apps/web run build
npm --prefix apps/web run lint
npm --prefix apps/web test
services/agent-runtime/.venv/bin/python -m pytest showcase/tests -q
services/agent-runtime/.venv/bin/ruff check showcase
```

The showcase has focused offline tests, a real browser walkthrough and existing
Spring/PostgreSQL/LangGraph integration checks. It adds no analytics backend,
schema migrations or security bypasses. Counts use bounded authorized pages;
“+” means more records exist. Workflow layouts are browser-local, traces are
transient, and recorded dashboard activity is a bundled public synthetic fixture,
not a tenant history feed. Only light theme styling is supplied. Hosted LLM
execution is optional and not validated by this showcase.

For detailed operations see [the console guide](docs/engineering/web-console-operations.md),
[tenant access](docs/engineering/tenant-access-operations.md),
[conversations](docs/engineering/conversation-operations.md),
[database roles](docs/engineering/database-operations.md) and [AGENTS.md](AGENTS.md).
