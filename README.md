# AegisOps

A self-healing operations platform for a simulated server fleet. AegisOps watches the servers, detects attacks
and failures in real time, and lets an AI agent fix them on its own — blocking IPs, isolating or restarting
servers — with a human in the loop when it isn't sure, and a full audit trail of every action.

Semester project for the *Programming Frameworks* course, built by a team of three.

```
 Go probe ──metrics/traffic──▶ Kafka ──▶ Quarkus engine ──critical anomaly──▶ Kafka
 (fake fleet + chaos)                     (sliding windows)                     │
        ▲                                                                       ▼
        │ gRPC                                                         commander (AI agent)
   telemetry ◀────────────── gRPC: isolate / restart / stop chaos ─────────────┤
                                                                                │
   shield    ◀────────────── gRPC: block / unblock IP ──────────────────────────┘
```

**The demo in one sentence:** we launch a DDoS on `web-01`, the engine detects it within seconds, the AI picks the
DDoS runbook, blocks the attacking IPs, verifies the traffic is back to normal and writes the post-mortem.

---

## Contents

- [Architecture](#architecture)
- [Repository layout](#repository-layout)
- [Tech stack](#tech-stack)
- [Getting started](#getting-started)
- [Contracts](#contracts)
- [Team and ownership](#team-and-ownership)
- [How we work](#how-we-work)
- [Status](#status)

---

## Architecture

AegisOps follows the **Pyramid architecture**: every business module is one pyramid, and every pyramid has the
same three tiers. Each layer is its own Maven sub-project, so a dependency that breaks the rules is simply not on
the classpath — the code doesn't compile.

```
              /\         service-api       the FACADE: the only way into the module
             /WS\        Tier 1  ws-rest · ws-grpc · ws-kafka          (presentation)
            /----\
           /SERV- \      Tier 2  service-impl: CRUD + business services (business)
          / ICE    \
         /----------\
        /    DAL     \   Tier 3  dal-api → dal-jpa · dal-grpc · dal-messaging   (data)
       /--------------\
      /     infra      \  Foundation: records, enums, event payloads — no dependencies
     ------------------
```

**The rules**

| From | May depend on | Never on |
|---|---|---|
| `ws-*` | `service-api` | `service-impl`, any `dal-*` |
| `service-impl` | `service-api`, `dal-api`, other modules' `service-api` | DAL implementations, other modules' internals |
| `dal-*` implementations | `dal-api`, `infra` | services, WS |
| `infra` | `core-infra` only | everything else |

- Dependencies only point **down**.
- Each repository belongs to exactly **one** CRUD service.
- Modules talk **apex to apex**: through the other module's facade, never its internals.

The three modules are `telemetry`, `shield` and `commander`. Things outside the Java pyramids — the Go probe,
the Quarkus engine and the shared contracts — keep their own internal three-tier structure.

## Repository layout

```
AegisOps/
├── core/
│   └── core-infra/            shared foundation: Severity, AnomalyType, errors (problem+json),
│                              trace id, event envelope, Kafka topics, IP checks
├── modules/
│   ├── telemetry/             M1 — servers, topology, chaos scenarios and runs
│   │   └── telemetry-infra/
│   ├── shield/                M2 — users, threshold rules, blocklist, anomalies, audit
│   │   └── shield-infra/
│   └── commander/             M3 — incidents, remediation saga, AI decisions, post-mortems
│       └── commander-infra/
├── apps/                      assembly layer: thin Spring Boot launchers that pick pyramid pieces
│   ├── telemetry-app/         M1 — runs the telemetry pyramid
│   ├── shield-app/            M2 — runs the shield pyramid
│   └── commander-app/         M3 — runs the commander pyramid
├── shield-engine/             Quarkus detection engine (M2)
├── aegis-probe/               Go fleet simulator + chaos injector (M1)
├── aegis-proto/               Java gRPC stubs generated from proto/
├── proto/                     gRPC contracts (.proto)
├── events/                    Kafka event JSON Schemas + examples
├── extensions/                extension APIs: llm-service-api (RemediationPlanner)
├── drivers/                   its drivers: llm-rules (fallback), llm-ollama (LangChain4j + Ollama + RAG)
├── architecture-tests/        ArchUnit: the Pyramid rules, checked on every build
├── deploy/                    docker-compose: PostgreSQL + pgvector, Kafka (KRaft), Ollama, Prometheus, Grafana
└── .github/                   CI, PR and issue templates
```

Each module grows into the full pyramid as the weeks go by (`<module>-dal-jpa`, `<module>-service-api`,
`<module>-ws-rest`, …). The slots are listed in each module's `pom.xml`.

## Tech stack

| Area | Technology |
|---|---|
| Core services | Java 21, Spring Boot 4.1, Spring Data JPA, Flyway, Spring Security (JWT), Spring Kafka, Spring gRPC |
| Detection engine | Quarkus 3 (Kafka messaging, gRPC, fault tolerance) |
| Fleet simulator | Go 1.23 (goroutine per server, gRPC, Kafka) |
| AI agent | LangChain4j + Ollama, RAG over runbooks (pgvector), rule-based fallback |
| Messaging | Apache Kafka 3.8 (KRaft) |
| Database | PostgreSQL 16 + pgvector — one database per service |
| Contracts | Protocol Buffers (buf), JSON Schema |
| Observability | Micrometer, Prometheus, Grafana, JSON logs with a trace id |
| Build / CI | Maven wrapper, GitHub Actions |

## Getting started

### Prerequisites

- JDK 21
- Docker (with Compose)
- Go 1.23 — only if you work on the probe
- Nothing else: Maven comes with the wrapper (`./mvnw`)

### 1. Start the infrastructure

```bash
docker compose -f deploy/docker-compose.yml up -d
```

This starts PostgreSQL (with `telemetry_db`, `shield_db`, `commander_db`), Kafka with every topic and its
`.dlq`, and Ollama. The first time, pull the model:

```bash
docker exec -it aegisops-ollama-1 ollama pull llama3.2           # the chat model
docker exec -it aegisops-ollama-1 ollama pull nomic-embed-text   # the embeddings for RAG
```

The LLM planner is off unless `AEGIS_LLM_ENABLED=true` (see [docs/NicheIntegration-M3.md](docs/NicheIntegration-M3.md)).

Metrics and dashboards (optional):

```bash
docker compose -f deploy/docker-compose.yml --profile monitoring up -d   # Prometheus :9090, Grafana :3000
```

From your IDE, Kafka is on `localhost:9094`; containers use `kafka:9092`.

### 2. Configure

```bash
cp .env.example .env      # then replace the CHANGE_ME values
```

`.env` is ignored by Git. Never commit secrets.

### 3. Build and test

```bash
./mvnw verify                                   # everything
./mvnw -pl core,modules -amd verify             # the Pyramid: core + modules + the 3 apps
./mvnw -pl shield-engine -am verify             # one service
./mvnw -pl apps/shield-app -am verify           # one app (telemetry-app, shield-app, commander-app)
./mvnw -pl architecture-tests -am verify        # the Pyramid rules (ArchUnit)
```

```bash
cd aegis-probe && go test -race ./...           # Go probe
python .github/scripts/validate_events.py       # event examples vs schemas (pip install jsonschema)
```

On Windows, use `mvnw.cmd` instead of `./mvnw`.

### Ports

| Unit | Ports |
|---|---|
| telemetry-app | HTTP 8081 · gRPC 9191 |
| shield-app | HTTP 8082 · gRPC 9192 |
| shield-engine | HTTP + gRPC 8083 |
| commander-app | HTTP 8084 |
| aegis-probe | gRPC 50051 · HTTP 2112 |
| PostgreSQL · Kafka · Ollama | 5432 · 9092 (host 9094) · 11434 |
| Prometheus · Grafana | 9090 · 3000 |

## Contracts

The contracts are what lets three people work in parallel. They are owned by **all three of us**: any change
goes through a pull request approved by everyone.

- **gRPC** — `proto/aegisops/v1/*.proto`. Never change or reuse a field number, only add fields.
  CI runs `buf lint` and `buf breaking` on every PR.
- **Kafka events** — `events/schemas/*.schema.json`, one envelope + one payload schema per topic.
  Key = `serverId`, consumers are idempotent (`processed_event` table), 3 failures → `<topic>.dlq`.
  CI validates every example in `events/examples/` against its schema.
- **Facades** — each module's `service-api` is a contract too, with the same rule.

| Topic | Producer | Consumers |
|---|---|---|
| `aegis.telemetry.metrics` / `.traffic` | aegis-probe | shield-engine |
| `aegis.chaos.lifecycle` | telemetry | commander, shield |
| `aegis.alerts.critical` | shield-engine | commander, shield |
| `aegis.firewall.commands` | shield | aegis-probe, shield-engine |
| `aegis.remediation.completed` | commander | telemetry, shield |

REST APIs live under `/api/v1`, errors use `application/problem+json` with a `traceId`, and every request
carries `X-Trace-Id` through HTTP, gRPC metadata and Kafka headers.

## Team and ownership

Each member owns a **whole pyramid**, top to bottom, plus a niche engine and one team-wide job.

| | M1 | M2 | M3 |
|---|---|---|---|
| Module | `telemetry` | `shield` | `commander` |
| Niche engine | `aegis-probe` (Go) | `shield-engine` (Quarkus) | LLM extension + Ollama driver (LangChain4j) |
| Team-wide job | CI/CD, docker-compose, app assembly | security / JWT, DB conventions, `core` | observability, docs, demo, architecture tests |
| Branch | `m1-telemetry` | `m2-shield` | `m3-commander` |

Shared, changed only by a PR approved by all three: `proto/`, `events/`, `aegis-proto/`, `core/` and the
three facades.

## How we work

- **One-week sprints.** Monday planning, a two-minute async check-in every day (*done / doing / blocked*),
  Friday integration + demo + retro.
- **Branches.** Work on your branch or `feat/<scope>-<topic>`, merge into `main` at least once a week.
- **Commits.** [Conventional Commits](https://www.conventionalcommits.org): `feat(probe): add memory leak chaos`.
  Scopes: `probe`, `telemetry`, `shield`, `engine`, `commander`, `core`, `proto`, `events`, `deploy`, `ci`, `docs`.
- **Reviews.** M1 reviews M2, M2 reviews M3, M3 reviews M1. Done = the PR template checklist is ticked.

Full conventions: [`docs/conventions.md`](docs/conventions.md) · decisions log: [`docs/decisions.md`](docs/decisions.md).

## Status

| Weeks | Phase | Milestone | |
|---|---|---|---|
| W0 | Kick-off: repo, CI, contracts | — | ✅ done |
| W1 | Pyramid restructure + facades | foundation layer (`core-infra`, `*-infra`) | 🚧 in progress |
| W2–W4 | Phase 1 — DAL, services, REST per module | 3 apps up, secured REST, probe answers `GetSnapshot` | |
| W5–W8 | Phase 2 — gRPC + Kafka wiring, engines | DDoS scenario end-to-end | |
| W9–W12 | Phase 3 — saga, resilience, Docker, monitoring | both scenarios, a killed replica, LLM down | |
| W13–W16 | Phase 4 — hardening, docs, rehearsals | final defense | |
