# Enterprise AI Agent Platform

An AI engineering **portfolio showcase**, not a production SaaS. From EAAP-018
onward, each milestone delivers a small working demo, minimal UI and focused
offline tests while preserving existing security controls.

AI agent orchestration and management platform. The Spring control plane provides tenant-authorized agents, knowledge ingestion/retrieval, controlled LangGraph question answering and human-approved tool execution. EAAP-008 adds the functional React tenant operations console: login, tenant verification, agents, documents/search, single-turn execution, proposals/approvals and follow-up tasks. See [console setup and walkthrough](docs/engineering/web-console-operations.md) and [ADR 0007](docs/architecture/decisions/0007-tenant-operations-console.md). EAAP-009 adds invite-only accounts and Team & Access membership administration; see [tenant access operations](docs/engineering/tenant-access-operations.md) and [ADR 0008](docs/architecture/decisions/0008-tenant-invitations-and-access-management.md). EAAP-010 adds private persistent multi-turn conversations with bounded history and durable request-id replay protection; see [conversation operations](docs/engineering/conversation-operations.md). Unrestricted public signup, external business integrations, billing and production hosting remain outside scope.

## Run the complete local project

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

## Prerequisites

For host development: **JDK** 21 (including `javac`, with `JAVA_HOME` set correctly), Python 3.12, uv 0.13.9, Node.js 22.12 or newer within major 22, and npm. Initial dependency downloads require network access. Maven is downloaded and checksum-verified by the wrapper; no global Maven install is needed. On POSIX systems install `unzip` and `sha256sum` or `shasum` so the wrapper validates the pinned ZIP archive. Commands below assume a POSIX shell; Windows can use `mvnw.cmd` for Maven.

For containers: Docker Engine and Docker Compose v2 or newer with Buildx support. No host Java/Python/Node is required for Compose. Allow build-time headroom on a 16 GB RAM development machine; configured runtime memory caps total 2 GiB, excluding Docker/build overhead.

## Start applications on the host

Run each in a separate terminal from the repository root:

```sh
cd services/control-plane
./mvnw spring-boot:run
```

```sh
cd services/agent-runtime
uv sync --locked
uv run --locked uvicorn agent_runtime.main:app --host 127.0.0.1 --port 8000 --no-server-header --no-proxy-headers
```

```sh
cd apps/web
npm ci
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
```

The Java server uses port 8080 (`PORT` overrides it). Python defaults to production-safe settings: debug and documentation routes are disabled, no CORS middleware is installed, and `APP_ENV` accepts only `development`, `test`, `production`, or explicit `pilot`. `APP_ENV` defaults to `production`; local Compose sets `development` without enabling debug or docs. Health checks do not require PostgreSQL or credentials.

| Component | Host URL | Expected result |
| --- | --- | --- |
| Control plane | `http://127.0.0.1:8080/actuator/health` | `{"status":"UP"}` |
| Agent runtime | `http://127.0.0.1:8000/health` | `{"status":"ok","service":"agent-runtime"}` |
| Frontend dev server | `http://127.0.0.1:5173` | Tenant operations login |
| Frontend Compose preview | `http://127.0.0.1:4173` | Built tenant operations console |

Spring permits anonymous `GET /actuator/health` and JSON `POST /api/v1/auth/login`; tenant context and agent configuration routes require a valid bearer and live membership. OWNER/ADMIN manage agent configurations; MEMBER has read access. Unspecified paths remain denied. See [authentication operations](docs/engineering/authentication-operations.md). Security filters and CSRF protection remain enabled, no development user is generated, and health details/other Actuator endpoints are not exposed.

## Environment configuration

Copy `.env.example` to the ignored root `.env` and set four different unique **local development** passwords: `POSTGRES_PASSWORD`, `MIGRATION_DB_PASSWORD`, `DB_PASSWORD`, and `IDENTITY_OPERATOR_DB_PASSWORD`. The example intentionally has no passwords. Do not commit `.env` or use these development settings in production. The regular control plane receives only `DB_PASSWORD`; bootstrap/migration credentials are never embedded in application images. Python/frontend receive no database credentials.

`POSTGRES_USER` and `POSTGRES_DB` default to `eaap_dev`. This is the local database bootstrap account; ordinary Java runtime uses `eaap_runtime` and one-shot migrations use `eaap_migration`; offline identity bootstrap uses `eaap_identity_operator`. `DB_URL` configures the host Java JDBC URL (Compose supplies its internal PostgreSQL DNS address). Hibernate cannot create schemas, Flyway is disabled during normal startup, and the connection pool has a zero idle minimum. `APP_ENV` configures the Python environment label. Host commands read process environment; they do not automatically load the root `.env`.

The browser uses relative `/api/v1/` paths through Vite's fixed Spring proxy: host development to `127.0.0.1:8080`, web container to `control-plane:8080`. No browser API URL or secret is required. Tokens stay in memory; reload requires login. Old VITE API URL settings are unused. See [console operations](docs/engineering/web-console-operations.md).

## Docker Compose

```sh
cp .env.example .env
# Edit .env and set all four distinct passwords before continuing.
docker compose config --quiet
docker compose up -d --wait postgres
docker compose build control-plane
# Administrator-only pgvector provisioning is required before V4.
docker compose exec -T postgres sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -f /opt/eaap/knowledge-extension.sql'
# Export MIGRATION_DB_PASSWORD from your local secret source, without echoing it.
docker compose run --rm --no-deps -e MIGRATION_DB_PASSWORD control-plane --spring.profiles.active=migration
docker compose up --build --wait
docker compose ps
docker compose logs --tail=100
docker compose down
```

Use either host servers or Compose to avoid port conflicts. All published development ports bind to `127.0.0.1`; PostgreSQL has no published host port. Services share Compose's default network and resolve each other by service name. Browser requests stay on the web origin; the web proxy reaches Spring using Compose DNS. Process health intentionally does not depend on database startup or migration state. Data persists in the `postgres-data` named volume when containers stop; do not remove the volume unless intentionally discarding local data. Existing EAAP-001 volumes need explicit [role provisioning](docs/engineering/database-operations.md) before migration; initialization scripts never reset them automatically.

See [container operations](infrastructure/docker/README.md) for exact image versions, health checks, resource caps, and pgvector verification. Vite preview serves the built frontend for local development only; production hosting is outside this task.

## Validation and CI

```sh
cd services/control-plane
./mvnw -B -ntp verify
```

```sh
cd services/agent-runtime
uv sync --locked
uv run --locked ruff check .
uv run --locked ruff format --check .
uv run --locked pytest
```

```sh
cd apps/web
npm ci
npm run lint
npm run typecheck
npm test
npm run build
```

Java `verify` requires Docker: it covers HTTP security/liveness with an unavailable database, then agent configuration/lifecycle/concurrency, login/JWT/membership/bootstrap and Flyway/schema/role/RLS behavior using a disposable Testcontainers PostgreSQL instance. No development data is used. The migration and isolation design is recorded in [ADR 0001](docs/architecture/decisions/0001-postgresql-tenant-isolation.md). Python tests cover response/schema, hidden docs, safe settings, and lack of permissive CORS. Vitest exercises login, tenant isolation in UI state, feature interactions and approval safeguards using test-only HTTP fixtures and jsdom.

GitHub Actions runs these components independently with read-only repository permissions, immutable action SHAs, and no deployment or paid API calls. See [EAAP-001 evidence](docs/tasks/EAAP-001.md) and [EAAP-002 evidence](docs/tasks/EAAP-002.md) for executed checks and limitations; a workflow definition alone is not evidence of passing CI.

Controlled agent execution (EAAP-006): [local provider setup, API checks and failure diagnosis](docs/engineering/agent-execution-operations.md). Hosted execution is opt-in; no API key is needed for startup or automated tests.

Trusted tool approval (EAAP-007): [offline two-account proposal, review and task execution](docs/engineering/tool-approval-operations.md). Manual proposals need no paid model; self-approval is prohibited.

Agent evaluation (EAAP-011): [synthetic benchmark CLI](evaluation/README.md) and [operations](docs/engineering/agent-evaluation-operations.md). Offline runs measure actual local embeddings/pgvector and deterministic boundaries. Hosted quality requires a separate explicitly authorized, bounded experiment; no paid calls occur in CI.

## Opt-in secure pilot and recovery

EAAP-012 adds a separate HTTPS pilot profile with file-delivered secrets, private dependency networks and authenticated encrypted logical backup/restore. Start with [pilot operations](docs/engineering/pilot-deployment-operations.md), [recovery](docs/engineering/backup-and-disaster-recovery.md), [operational threat model](docs/security/operational-threat-model.md) and [privacy proposal](docs/security/data-retention-and-privacy.md). The normal development commands above retain their behavior. This foundation is pending architect acceptance and does not authorize a public deployment.

EAAP-013 documents the supported Spring upgrade and layered login protection in [identity ingress operations](docs/engineering/identity-ingress-operations.md). The pilot keeps forwarded-header trust disabled; see [delivery evidence](docs/tasks/EAAP-013.md).

## Synthetic business validation

EAAP-015 adds authenticated, bounded organization discovery and a first-use guide.
After signing in, choose an organization by name and current role; the server
still verifies membership before entry. Manual tenant UUID entry remains a support
fallback. Apply V9 offline before using this version; do not edit earlier
migrations or use development data as acceptance fixtures.
See [onboarding operations](docs/engineering/onboarding-and-tenant-operations.md),
[ADR0014](docs/architecture/decisions/0014-guided-onboarding-and-tenant-discovery.md),
[privacy lifecycle design](docs/security/privacy-lifecycle-implementation-plan.md),
[human usability protocol](docs/product/human-usability-test-plan.md),
[hosted-quality plan](docs/product/hosted-quality-evaluation-plan.md) and
[EAAP-015 evidence](docs/tasks/EAAP-015.md). The studies are prepared, not executed;
no paid inference is authorized by this milestone.

EAAP-014 adds the fictional Atlas Learning Center scenario: [reproducible HTTPS browser operations](docs/engineering/business-pilot-operations.md), [usability and product gaps](docs/product/pilot-usability-assessment.md), [architecture boundaries](docs/architecture/decisions/0013-business-pilot-and-product-validation.md) and [delivery evidence](docs/tasks/EAAP-014.md). It uses disposable tenant data, actual local semantic retrieval and explicitly synthetic model responses; it does not establish hosted answer quality or human usability.


## Tenant Gemini configuration

EAAP-016 now uses **Gemini 3.1 Flash-Lite** with tenant-specific encrypted keys.
Sign in, select your organization, then open **Settings** as OWNER/ADMIN to save
or replace its API key. Saved keys are never returned to the browser; saving does
not invoke the model. Deliberate agent requests send authorized context to Google
and may incur charges.

Use the [Gemini operations runbook](docs/engineering/gemini-operations.md) to
configure the external master key and the opt-in `compose.gemini.yaml` overlay.
V11 is required. Existing authorization, knowledge, conversation privacy, quotas,
citations and separate-manager approval remain in force. The default without
this overlay remains the existing explicitly configured provider.

See [ADR 0016](docs/architecture/decisions/0016-tenant-gemini-credentials.md) and
[EAAP-016 evidence](docs/tasks/EAAP-016.md). Live Gemini acceptance and delivery
remain pending. The earlier [Ollama operations](docs/engineering/local-ollama-operations.md)
and [ADR 0015](docs/architecture/decisions/0015-local-ollama-inference.md) preserve
the unsuccessful local-model investigation; no new local model is downloaded.

## Advanced RAG

Knowledge Search supports **Dense** (the preserved default), **Lexical** (PostgreSQL
full text) and **Hybrid** (bounded reciprocal rank fusion). Optional deterministic
token coverage reranking preserves original citation identity; neural reranking is
deferred. All modes enforce current membership, agent associations and FORCE RLS.
No additional search service or paid API is needed. The existing console shows
retrieval mode, ranking, original source/chunk IDs and measured search latency.

[EAAP-017](docs/tasks/EAAP-017.md) records the architecture, actual core-v1 quality
and latency comparisons, regressions, security evidence and synthetic demonstration.
Reproduce with existing pinned local E5 assets:

```sh
python3 -m evaluation.advanced_rag --model-dir /path/to/prepared/e5-model \
  --output /tmp/advanced-rag-demo
```

Existing documents are preserved by a forward expression-index migration.
Execution/conversation retrieval can opt into hybrid with
`KNOWLEDGE_EXECUTION_RETRIEVAL_MODE=HYBRID`; citation validators remain unchanged.

## Three typed tools — EAAP-018

The **Ask an agent → Show simulated tool workflow** view (also **Three-tool demo**)
connects dense `knowledge.search`, four-operation `utility.calculate`, and the
existing human-approved follow-up action. A fixed, explicitly simulated plan reads
250 MAD and 3 applicants from a synthetic admission document, calculates 750 MAD,
and creates exactly one task after a different manager approves. Calls, arguments,
results and approval status are visible. No paid API or database migration.
[Reproduce the offline demo and inspect its actual trace](docs/tasks/EAAP-018.md).

## Multi-agent orchestration — EAAP-019

**Multi-Agent Demo** runs a real LangGraph: Researcher → Analyst → Reviewer, with
at most one revision for invalid or missing citations. It reuses authorized dense
knowledge search and original source identities. The three roles are explicitly
deterministic simulation; real model collaboration is deferred. The console shows
each contribution, uncertainty, the final cited answer and an execution timeline.
[Run the offline demo and inspect successful/rejected-citation traces](docs/tasks/EAAP-019.md).

## Visual Workflow Builder — EAAP-020

**Workflow Builder** provides a draggable React Flow canvas, display-label editing,
validated tenant-local save/load and JSON import/export. Only the supported
Researcher → Analyst → Reviewer template can run through the existing EAAP-019
API. Returned citations, verdict and timeline appear beside completed-node highlights.
Layouts do not change the fixed deterministic backend or enable arbitrary execution.
[Demo, schema, focused checks and limitations](docs/tasks/EAAP-020.md).
