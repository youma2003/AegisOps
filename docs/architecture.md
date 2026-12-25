# AegisOps architecture — Pyramid + 3-tier

Status: **proposal, to validate with the team and the professor** (2026-11-14).
Reference: [The Pyramid Architecture](https://github.com/thevpc/the-pyramid-architecture) (whitepaper v1.0 + PetStore example).

## 1. Pyramid and 3-tier are the same thing, at two scales

The professor asked for both. They fit together: **every business module is one pyramid, and every pyramid has
exactly the 3 tiers.**

```
                 /\        service-api   ← the FACADE: the only door into the module (apex)
                /WS\       Tier 1  Presentation   ws-rest, ws-grpc, ws-kafka
               /----\
              /SERV- \     Tier 2  Business        service-impl (CRUD services, business services, facade impl)
             / ICE    \
            /----------\
           /    DAL     \  Tier 3  Data            dal-api (interfaces) + dal-jpa, dal-grpc, dal-messaging
          /--------------\
         /     infra      \  Foundation            domain records, enums, DTOs (no dependencies)
        --------------------
```

Rules (the "Convergence Rule"), enforced by Maven dependencies, so a violation does not compile:

| From | May depend on | Never on |
|---|---|---|
| `ws-*` | `service-api` | `service-impl`, any `dal-*` |
| `service-impl` | `service-api`, `dal-api`, other modules' `service-api` | `dal-jpa` (or any DAL implementation), other modules' `service-impl` or `dal-*` |
| `dal-jpa`, `dal-grpc`, `dal-messaging` | `dal-api`, `infra` | services, WS |
| `service-grpc-cli` | `service-api` | anything else of the module |
| `infra` | `core-infra` only | any other layer, other modules' `infra` |

Inside a module: **each repository is owned by exactly one CRUD service**; business services call CRUD services,
never repositories.

Between modules: **apex to apex only.** Module A calls Module B through B's facade (`service-api`), never its internals.

## 2. The three AegisOps modules = the three members

| Module | Owner | Facade (apex) | Owns (DAL) |
|---|---|---|---|
| `telemetry` | M1 | `TelemetryModule` | server, topology_link, chaos_scenario, chaos_run, server_status_history |
| `shield` | M2 | `ShieldModule` | app_user, threshold_rule, blocked_ip, anomaly_record, audit_entry |
| `commander` | M3 | `CommanderModule` | incident, remediation_step, ai_decision, postmortem, runbook |

### Anatomy of one module (example: telemetry)

```
modules/telemetry/
├── telemetry-infra              Server, TopologyLink, ChaosScenario, ChaosRun, ServerStatus, ChaosType (records/enums)
├── telemetry-dal-api            ServerRepository, ChaosRunRepository, ...   ProbeGateway   TelemetryEventPublisher
├── telemetry-dal-jpa            JPA entities + Spring Data + Flyway scripts           → PostgreSQL telemetry_db
├── telemetry-dal-grpc           ProbeGateway implementation                           → Go aegis-probe (gRPC :50051)
├── telemetry-dal-messaging      TelemetryEventPublisher implementation                → Kafka aegis.chaos.lifecycle
├── telemetry-service-api        TelemetryModule  (the facade interface)
├── telemetry-service-impl       ServerCrudService, ChaosRunCrudService, ChaosService, TelemetryModuleImpl
├── telemetry-service-grpc-cli   TelemetryModule implemented by calling InfraControlService remotely
├── telemetry-ws-rest            REST controllers  /api/v1/servers, /topology, /chaos
├── telemetry-ws-grpc            InfraControlService gRPC server → calls the facade
└── telemetry-ws-kafka           Kafka listeners (aegis.remediation.completed) → call the facade
```

`shield` and `commander` follow the same anatomy. Differences:

- `shield-dal-grpc` talks to the **Quarkus shield-engine** (`ShieldEngineService`); `shield-ws-grpc` serves `ShieldService`.
- `commander` has no `ws-grpc` (nobody calls it over gRPC) and depends on `telemetry-service-api` and
  `shield-service-api`: **the AI agent's tools are the facade methods** (`isolateServer`, `blockIp`, ...).
  In the running system those facades are wired to `telemetry-service-grpc-cli` and `shield-service-grpc-cli`.

Sub-projects not needed yet exist as **empty reserved slots** (recommended by the whitepaper), so the structure stays
symmetric and nothing has to be reorganised later.

### Our interpretation, to confirm with the professor

1. **Kafka listeners are `ws-kafka`**, not DAL. A listener is an entry point that calls the facade, like a REST
   controller. Putting it in DAL would make DAL call the service layer, which breaks the upward-only rule.
   Kafka *publishers* stay in `dal-messaging`, as the whitepaper says.
2. **Remote clients are gRPC (`service-grpc-cli`)**, not REST, because the project contracts specify gRPC between
   services. The whitepaper lists `service-grpc-cli` as a standard slot.
3. **No code generator for now.** The whitepaper's "minimal viable adoption" says to hand-write the first modules and add
   generation later (optional).

## 3. Extensions and drivers: the LLM

The whitepaper's own example of an extension is a language model with interchangeable drivers. It matches the
project's "LLM down → rule-based fallback" requirement:

```
extensions/llm-service-api/   RemediationPlanner: plan(PlanRequest) → Plan   (plain Java)
drivers/llm-ollama/           LangChain4j + Ollama + RAG on pgvector + PlanGuard + circuit breaker (M3's niche technology)
drivers/llm-rules/            rule-based runbook mapping: the fallback when the LLM is off, slow, down or wrong
```

`commander-service-impl` depends only on the extension API, never on a driver (checked by ArchUnit, §6).
Details and evaluation: [NicheIntegration-M3.md](NicheIntegration-M3.md).

## 4. Assembly layer (`apps/`): the deployable units

| App | Assembles | Port |
|---|---|---|
| `apps/telemetry-app` | telemetry ws-rest + ws-grpc + service-impl + dal-* + core | 8081 / gRPC 9191 |
| `apps/shield-app` | shield ws-* + service-impl + dal-* + core | 8082 / gRPC 9192 |
| `apps/commander-app` | commander ws-rest + ws-kafka + service-impl + dal-jpa + dal-messaging + telemetry-service-grpc-cli + shield-service-grpc-cli + llm-rules + llm-ollama + core-ws | 8084 |
| `apps/monolith/app-aegisops` *(bonus, not built)* | all modules with their **local** `service-impl` | 8080 |

The bonus monolith shows the whitepaper's "M/P model": the **same code** runs as 3 services or as 1 process; only the
assembly changes.

## 5. What stays outside the Java pyramid

| Part | Why | Internal structure (still 3 tiers) |
|---|---|---|
| `aegis-probe` (Go, M1) | other tech stack; an external system for `telemetry` | `internal/api` (gRPC) → `internal/service` (simulator, chaos) → `internal/dal` (Kafka) |
| `shield-engine` (Quarkus, M2) | other tech stack; an external system for `shield` | gRPC/Kafka entry → detection service → Kafka publisher |
| `proto/`, `events/`, `aegis-proto` | contracts shared by everyone | — |
| `core/` | shared foundation | `core-infra` (errors as problem+json, traceId), `core-ws` (TraceIdFilter, security config) |

## 6. Enforcement

- **Compile time:** each layer is its own Maven sub-project, so a forbidden dependency is not on the classpath.
- **Tests:** [`architecture-tests/`](../architecture-tests) with ArchUnit 1.5 (as in the PetStore example), part of the
  normal build, so CI runs it on every PR. `PyramidArchitectureTest` reads the compiled classes of core, the 3 modules and
  the LLM extension, and checks 12 rules:
  - per module (telemetry, shield, commander): ws → service-api only; nobody calls ws, service-impl or a DAL
    implementation; dal-api used only by service-impl and DAL implementations (layered architecture, empty layers fail);
  - between modules: no access to another module's DAL, ws or service implementation; no cycle between modules;
  - `core` knows no module; `infra` packages use no Spring, JPA, Kafka or gRPC; `@Entity` classes live in `dal.jpa`;
  - the LLM: the extension API knows no driver and no LangChain4j; commander's services never use a driver directly.

## 7. Observability (M3)

| What | How | Where |
|---|---|---|
| Metrics | Micrometer in each Spring app (`/actuator/prometheus`, tag `application`), Quarkus `/q/metrics` for shield-engine | `management.*` in each `application.properties` |
| Business metrics | `aegis_incidents_opened_total`, `aegis_incidents_closed_total{outcome}`, `aegis_incident_duration_seconds` (MTTR), `aegis_llm_plan_seconds`, `aegis_llm_fallback_total{reason}`, `aegis_llm_circuit_state` | commander `CompletionReporter`, llm-ollama `ResilientPlanner` |
| Scraping | Prometheus every 5 s, both addresses (compose service name / `host.docker.internal`) | `deploy/prometheus/prometheus.yml` |
| Dashboards | Grafana, provisioned (data source + "AegisOps overview": services, HTTP, incidents, MTTR, AI planner, JVM) | `deploy/grafana/` |
| Logs | profile `json` (set by docker compose): one JSON object per line (Logstash format) with the MDC `traceId`, the same id as the `X-Trace-Id` header and the Kafka `x-trace-id` header | `application-json.properties` |

Start: `docker compose -f deploy/docker-compose.yml --profile monitoring up -d` → Prometheus http://localhost:9090,
Grafana http://localhost:3000 (anonymous read-only viewer).
