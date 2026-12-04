# AegisOps — work method and planning

Status: **proposal for the team** (2026-11-14). Architecture: see [architecture.md](architecture.md).

## 1. How we divide the work

### Principle: vertical ownership, one pyramid per member

Each member owns **one complete pyramid, all 3 tiers** (DAL → Service → WS), plus a niche engine and one cross-cutting
duty. We do **not** split by tier (one person does all databases, another all REST): that would make everyone wait for
everyone, and nobody would cover all the technologies the course requires.

| | M1 | M2 | M3 |
|---|---|---|---|
| Pyramid module | `telemetry` | `shield` | `commander` |
| Niche engine | `aegis-probe` (Go) | `shield-engine` (Quarkus) | `llm` extension + `llm-ollama` driver (LangChain4j) |
| Cross-cutting duty | CI/CD, docker-compose, `apps/` assembly | security/JWT, DB conventions, `core` | observability, docs, demo, architecture tests |
| Branch | `m1-telemetry` | `m2-shield` | `m3-commander` |

### Shared parts: owned by everyone, changed only by a PR approved by all three

`proto/`, `events/`, `aegis-proto/`, `core/`, and **the three facade interfaces** (`*-service-api`): the facades are
the contracts between modules, exactly like the `.proto` files.

### Contract first, code second

1. Week 1: we agree on the **3 facades** (`TelemetryModule`, `ShieldModule`, `CommanderModule`) and the gRPC/Kafka contracts.
2. After that, each member works alone, using **fakes** of the other modules (a fake implementation of their facade)
   until the real one is ready.
3. We integrate on `main` **every week**, never only at the end.

## 2. Method: Scrum-lite with 1-week sprints

| When | What | Duration |
|---|---|---|
| **Monday** | Sprint planning: each member picks next week's issues from the board | 30 min |
| **Every day** | Short async check-in in the group chat: *done / doing / blocked* | 2 min |
| **Friday** | Integration: each member opens a PR from their branch to `main` | — |
| **Friday** | Mini demo of what works + retrospective (*keep / stop / try*) | 20 min |
| **Friday** | Weekly log in `docs/weekly-logs/W<nn>-M<n>.md` | 15 min |
| **W4, W8, W12, W16** | Milestone review with the professor (sprint review) | — |

### Tools

- **GitHub Projects board** with columns *Backlog → This sprint → In progress → In review → Done*.
- **One issue per task** (issue template), labels `M1`/`M2`/`M3`, `telemetry`/`shield`/`commander`/`shared`, and a
  milestone `W4`/`W8`/`W12`/`W16`.
- **PR review rotation:** M1 reviews M2, M2 reviews M3, M3 reviews M1. Shared contracts: all three approve.
- **Definition of done:** the checklist in the PR template.

## 3. Planning (16 weeks)

Suggested dates, with W1 starting Monday 2026-11-16. **Adjust to your academic calendar** (holidays, exams).

| Weeks | Dates (Mon) | Phase | Milestone |
|---|---|---|---|
| W0 | 11-09 | Kick-off, contracts, repository | ✅ done: repo, CI, proto, events |
| W1 | 11-16 | **Pyramid restructure + facades** | |
| W2–W4 | 11-23 → 12-07 | Phase 1 — Tier 3 + 2 + 1 of each module (REST + DB) | **W4: 3 apps up, secured REST, Go answers GetSnapshot** |
| W5–W8 | 12-14 → 01-04 | Phase 2 — gRPC + Kafka wiring, niche engines | **W8: DDoS scenario end-to-end** |
| W9–W12 | 01-11 → 02-01 | Phase 3 — saga, resilience, Docker, monitoring | **W12: both scenarios + kill a replica + LLM down** |
| W13–W16 | 02-08 → 03-01 | Phase 4 — hardening, docs, reports, rehearsals | **W16: final defense** |

### W1 — Pyramid restructure and facades (all)

| Who | Tasks |
|---|---|
| All | Validate `architecture.md` (and the 3 "interpretation" points with the professor). Write the 3 facade interfaces together (1-hour meeting) and merge them. |
| M1 | Restructure the repo: `modules/`, `apps/`, `core/` skeleton, Maven sub-projects with empty reserved slots; update CI. |
| M2 | `core-infra` (problem+json errors, traceId) and the JWT/security conventions shared by the 3 apps. |
| M3 | `tests/architecture-tests` (ArchUnit rules of `architecture.md` §1), wired in CI; GitHub Projects board with the W1–W4 issues. |

### W2–W4 — Phase 1: each pyramid from the bottom up

| Who | Tier 3 (DAL) | Tier 2 (Service) | Tier 1 (WS) | Niche engine |
|---|---|---|---|---|
| M1 | `telemetry-dal-jpa`: server, topology_link, chaos_scenario, chaos_run + Flyway | CRUD services + `TelemetryModuleImpl` | `telemetry-ws-rest` CRUD + `ApiKeyAuthFilter` | Go: fleet simulator (1 goroutine per server), `GetSnapshot`, `RegisterServer`; `telemetry-dal-grpc` calls it |
| M2 | `shield-dal-jpa`: app_user, threshold_rule, blocked_ip, audit_entry + Flyway | CRUD services, login/JWT, `ShieldModuleImpl` | `shield-ws-rest` + `RateLimitFilter` | Quarkus: project + Kafka consumer printing metrics |
| M3 | `commander-dal-jpa`: incident, remediation_step, postmortem + Flyway | CRUD services + `CommanderModuleImpl` | `commander-ws-rest` | `llm` extension API + `llm-ollama` driver answering a question about a runbook |

### W5–W8 — Phase 2: connecting the pyramids

| Who | Tasks |
|---|---|
| M1 | Go publishes metrics + traffic to Kafka; chaos generators (CPU, memory leak, latency, DDoS, crash). `telemetry-ws-grpc` (InfraControlService), `telemetry-service-grpc-cli`, `telemetry-dal-messaging` (ChaosInjectedEvent). |
| M2 | Quarkus sliding windows → CriticalAnomalyDetectedEvent; `shield-dal-grpc` (SyncRules, SyncBlocklist); `shield-ws-grpc` (BlockIp...), `shield-service-grpc-cli`, IpBlockedEvent. |
| M3 | `commander-ws-kafka` (alerts → incident, `@Async`); RAG over runbooks; AI tools = methods of `TelemetryModule` and `ShieldModule`, wired to the grpc-cli; `llm-rules` fallback driver. |
| All | Integration tests (Testcontainers); first full DDoS flow. |

### W9–W12 — Phase 3

| Who | Tasks |
|---|---|
| M1 | Dockerfiles, `compose.prod.yml` with 2 replicas + Nginx; e2e job in CI. *Bonus:* `apps/monolith/app-aegisops` (same code, one process). |
| M2 | Complete audit trail, blocklist expiry, rules cache, Quarkus native build + JVM vs native measures. |
| M3 | Remediation saga with compensation + idempotency, AWAITING_APPROVAL flow, post-mortems, Prometheus + Grafana dashboards. |

### W13–W16 — Phase 4 (all)

Chaos tests in CI, ≥ 70 % coverage, README + install guide, `NicheIntegration-M<n>.md` (one each), individual report
(5–8 pages), complete weekly logs, backup demo video (W15), 2 full rehearsals of the 15-min talk + Q&A.

### M2 — revised order for W2–W4 (2026-11-20)

Same scope as above, built **vertically** (one feature through every tier, then the next) instead of tier by tier,
so something works end to end within days and the pattern is learned once.

| # | Slice | Contents | Done when |
|---|---|---|---|
| A | Model fixes ✅ | `BlockedIp.serverId` (null = every server), `AnomalyRecord.resolvedAt` (null = active), idempotency of `blockIp`/`unblockIp` via table `processed_request` | build + tests green |
| B | **Rules** | Flyway `V1` `threshold_rule` → `shield-dal-api` + `shield-dal-jpa` → rule service in `shield-service-impl` → `GET/POST/PUT/DELETE /api/v1/rules` in `shield-ws-rest` | test against a real PostgreSQL (Testcontainers) |
| C | **Security** (W1 cross-cutting duty, needed by M1 and M3 before W4) | `core-ws`: JWT filter + security config + `TraceIdFilter`, problem+json handler; `app_user` + `POST /api/v1/auth/login` | the 3 apps can reuse it; 401/403 tested |
| D | **Blocklist, audit, anomalies** | same pattern as B; every change writes an audit line; `RateLimitFilter` | W4 milestone: secured REST |
| ∥ | **shield-engine** | Quarkus Kafka consumer printing `aegis.telemetry.metrics` | runs next to docker compose |

Open point for the team: `ShieldModule` (PR #3) was merged before M1 and M3 reviewed it; review it now, while
changing it costs nothing.

## 4. Risks specific to the new architecture

| Risk | Mitigation |
|---|---|
| Many Maven sub-projects (~10 per module) slow us down | Create only what W1–W4 need; others are empty reserved slots. One shared parent POM per module. |
| Facade changes break the other members | Facades are shared contracts: changes by PR approved by all three, added methods only (no renaming). |
| The restructure in W1 delays Phase 1 | M1 does the restructure early in W1 so M2 and M3 code in the new layout from day 1; existing code is minimal, nothing is lost. |
