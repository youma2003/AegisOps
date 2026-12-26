# Decisions log

One entry per decision or open question. Newest at the bottom.

## D1 — Spring Boot 4.1 instead of 3.x (2026-11-11)

The plan says Spring Boot 3, but Spring Initializr only offers 4.x now. The services use **Spring Boot 4.1.2**
(Java 21). Consequences: starters are renamed (`spring-boot-starter-webmvc`, ...) and gRPC is supported
natively (`spring-boot-starter-grpc-server` / `-client`, Spring gRPC). Check that Resilience4j and LangChain4j
starters you add are Boot-4 compatible.

## D2 — Shared Java stubs module `aegis-proto` (2026-11-11)

Java gRPC stubs are generated once, in `aegis-proto/`, from `proto/`. A Spring service adds `io.aegisops:aegis-proto` as a dependency when it starts using gRPC.
Go stubs will be generated with `buf generate` into `aegis-probe/gen/` and committed (M1, once Go + buf are installed).

## D3 — Kafka host port 9094 (2026-11-11)

Inside docker-compose services use `kafka:9092`; from the host / IDE use `localhost:9094`.

## D4 — Foundation layer of the pyramid (2026-11-14)

First Pyramid sub-projects, plain Java 21, no Spring/JPA. They inherit from the root POM (Java 21, JUnit, plugin versions).

- `core/core-infra` (`io.aegisops.core.infra`): shared vocabulary from the contracts — `Severity`, `AnomalyType`,
  errors (`AegisException`, `ErrorType`, `Problem` = problem+json body), `TraceIds`, `EventEnvelope`, `Topics`,
  `IpAddresses` (used by telemetry attacker IPs and the shield blocklist).
- `modules/<m>/<m>-infra` (`io.aegisops.<m>.infra`): the module's domain records, enums and event payloads,
  validated in their constructors. JPA entities stay in `<m>-dal-jpa` and map to these records.
- A module's `infra` depends **only on `core-infra`**. `Severity` and `AnomalyType` live there because shield
  and commander both use them.
- An event read by two modules has one record per consumer (shield `CriticalAnomalyPayload`, commander
  `AnomalyAlert`), so no module depends on another module's infra.
- To confirm by the owners: `ChaosRunStatus` values (RUNNING/STOPPED/FINISHED/FAILED), `StepStatus` values, the
  `IncidentStatus` transitions (from contracts figure 4), and the `runbook.code` column (`RB-01`) added to the runbook table.

## D5 — Commander's REST API behind core-ws JWT (2026-12-24, M3)

Commander reuses M2's `core-ws` security instead of its own: same `AEGIS_JWT_SECRET` and issuer as shield, roles
VIEWER < SRE < ADMIN. Reading needs VIEWER, approving / rejecting needs SRE (the actor is the token's user, no more
`X-Actor` header), creating runbooks needs ADMIN. The dashboard signs in through `POST /ui/login`, forwarded to
shield. Offline demo only: `aegis.demo.local-login=true` issues one SRE token locally (off by default).

## D6 — Closing the loop with `aegis.remediation.completed` (2026-12-24, M3)

New `commander-dal-messaging` (Kafka publisher, the Pyramid place for publishers). Every closed incident (RESOLVED,
COMPENSATED, ESCALATED, rejected) publishes `AutoRemediationCompletedEvent`; shield closes the anomaly. A publishing
failure is logged, never undoes the remediation. `aegis.events.enabled=false` turns it off in tests.

## D7 — LLM planner: LangChain4j + Ollama, RAG on pgvector, guard, fallback (2026-12-24, M3)

`drivers/llm-ollama`, off unless `aegis.llm.ollama.enabled=true`. llama3.2 answers in a JSON schema; runbooks are
retrieved with nomic-embed-text from commander's own PostgreSQL (`runbook_chunk`, Flyway V6, no extra server);
`PlanGuard` refuses unsafe plans; time limit 20 s + circuit breaker; any failure → rule-based plan. Measured: 9/10
correct, 10/10 safe (`drivers/llm-ollama/EVALUATION.md`). Details: `docs/NicheIntegration-M3.md`.

## D8 — Observability: Prometheus + Grafana as a compose profile (2026-12-24, M3)

The 3 Spring apps expose `/actuator/prometheus` (open, not routed by Nginx), shield-engine `/q/metrics`. Profile
`monitoring` starts Prometheus and a provisioned Grafana; Prometheus scrapes both the compose names and
`host.docker.internal`, so it works with the apps in Docker or on the laptop. JSON logs with the `traceId` in the
`json` profile, set by compose.

## D9 — Architecture tests in their own module (2026-12-24, M3)

`architecture-tests/` (root, test code only) depends on every module and runs ArchUnit on the compiled classes. A separate
module because a rule between modules needs all of them on the classpath. It is part of the normal reactor, so the
existing CI job runs it.

## D10 — Telemetry's REST API behind core-ws JWT (2026-12-26, M1)

Telemetry now uses the same `core-ws` security as shield and commander (contracts, section 10): same `AEGIS_JWT_SECRET`
and issuer. VIEWER reads, SRE isolates / reintegrates / restarts a server, ADMIN starts and stops chaos; `startedBy` is
the token's user. `X-API-Key` remains only for `/api/v1/probe/**` (reserved for the probe, no endpoint yet). gRPC for
commander is unchanged (`x-internal-token`).

## Open questions for the teacher (week 0)

- [ ] NAF / Nuts: packaging only, or also the Nuts Application Framework APIs?
- [ ] Is Go accepted as M1's niche technology?
- [ ] Is Spring Boot 4 acceptable (see D1)?
