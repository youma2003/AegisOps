# Niche technology integration — M1: a server fleet simulator in Go (gRPC + Kafka)

**Owner:** M1 (telemetry). **Code:** `aegis-probe/` (the Go program), `proto/aegisops/v1/probe.proto` (the contract),
`modules/telemetry/telemetry-dal-grpc/` (the Java client), wired in `apps/telemetry-app`.

## 1. What it does

AegisOps needs servers to watch, attack and repair. `aegis-probe` simulates them: it produces their metrics and their
traffic, injects chaos (DDoS, CPU spike, memory leak, latency, crash) and **reacts to the repairs**. When shield blocks
an attacker's IP, that IP's traffic really disappears from the simulation, and the server goes back to normal.

This closes the loop: commander does not assume that its plan worked, it reads the probe's new metrics and checks.

```
 telemetry-app ──gRPC ProbeService :50051──►  ┌──────────── aegis-probe (Go) ───────────┐
   register, start/stop chaos,                │ internal/api    gRPC server,            │
   isolate, restart, snapshot                 │                 firewall consumer       │
                                              │ internal/fleet  servers, chaos, blocks  │
 shield-app ──aegis.firewall.commands──────►  │ internal/dal    Kafka publisher         │
                                              └───────────────────┬─────────────────────┘
                                                                  │ aegis.telemetry.metrics  (every 500 ms)
                                                                  │ aegis.telemetry.traffic  (every 1 s)
                                                                  ▼
                                                       shield-engine (detection)
```

## 2. Technologies and versions

| Piece | Choice | Why |
|---|---|---|
| Language | **Go 1.26** | goroutines and channels are built in, and it compiles to one small static binary |
| RPC | **grpc-go 1.85.0**, protobuf-go 1.36.12 | the same `.proto` file generates the Go server and the Java client |
| Kafka client | **segmentio/kafka-go 0.4.51** | written in Go, no C library, so the binary stays static (`CGO_ENABLED=0`) |
| Logs | `log/slog` (standard library), JSON | structured logs without a dependency |
| Image | `distroless/static`, non-root user | only the binary: no shell, no package manager |

There are only 3 direct dependencies (`go.mod`). The generated code (`aegis-probe/gen/`) is committed, so building the
image needs no `protoc`.

## 3. How it fits the Pyramid

For the telemetry pyramid, the probe is an **external system**, like a database: it is reached from the data access tier.

- `telemetry-dal-api`: the `ProbeGateway` interface. Plain Java, no gRPC.
- `telemetry-dal-grpc`: `GrpcProbeGateway` implements it with the generated stub and translates gRPC errors into the
  project's own exceptions.
- `telemetry-service-impl` only knows `ProbeGateway`. Replacing the simulator by real servers would be a new
  implementation of that interface, with no change in the business tier.

Inside the probe, the same three roles are Go packages:

| Package | Role | Depends on |
|---|---|---|
| `internal/api` | entry points: gRPC server, `aegis.firewall.commands` consumer | `fleet`, `dal` (id generator only) |
| `internal/fleet` | the simulation, the business rules | **the standard library only**: no gRPC, no Kafka |
| `internal/dal` | publishes to Kafka in the common envelope | `fleet` (its data types) |

ArchUnit checks the Java side on every build. It does not read Go, so the Go side is a convention.

## 4. How it works

### 4.1 Concurrency: goroutines around one protected state

`cmd/probe/main.go` starts one goroutine for each independent job: publish metrics, publish traffic, read the firewall
commands, serve gRPC, serve `/healthz`. gRPC itself runs each call in its own goroutine.

They all share one `Fleet`, protected by a **`sync.Mutex`**: each public method takes the lock, works in memory, and
returns copies. No network call happens under the lock, so a slow Kafka never blocks a gRPC call.

**Difference with the plan:** the contract suggested one goroutine *per server*. A server's metrics are computed from
its state when somebody asks (baseline + noise + effect of the chaos), so a server has nothing to do between two
samples. One loop for the fleet gives the same result, and all servers are sampled at the same instant.

Stopping is clean: SIGTERM cancels one `context`, the loops end, gRPC finishes the calls in progress
(`GracefulStop`), then the publisher sends what is left.

### 4.2 The simulation (`fleet.go`)

| Chaos | Effect (`i` = intensity, 0 to 1) |
|---|---|
| `DDOS_FLOOD` | about `100 + 900·i` requests/s **per attacker**; CPU +55·i, latency +1500·i ms, errors +0.3·i |
| `CPU_SPIKE` | CPU +70·i |
| `MEMORY_LEAK` | memory +i % **per second**: it grows with time |
| `LATENCY_INJECTION` | latency +2000·i ms |
| `CRASH` | server DOWN |

- A server becomes `DEGRADED` above 90 % CPU, 90 % memory, 1000 ms latency or 10 % errors.
- **Blocking works in proportion:** with one attacker out of two blocked, half of the DDoS effect remains; with both
  blocked, the server is normal again, even though the chaos is still running.
- One chaos at a time per server. A restart puts the server DOWN for 3 s and clears its chaos. If the
  server is isolated, it stays ISOLATED instead: a planned repair must not raise a false "server down" alert.
- An isolated server receives no traffic.

### 4.3 gRPC: errors are part of the contract

| Situation | Go answer | What the Java side does |
|---|---|---|
| start a chaos where one is running | `ALREADY_EXISTS` | HTTP 409 |
| snapshot of an unknown server | `NOT_FOUND` | HTTP 404 |
| action refused (restart, isolate...) | `ActionResult{success=false, message}` | a result, not an error |
| stop a chaos that is not running | `success=true` | nothing to stop is what the caller wanted |
| probe down or too slow | — | 3 s deadline on every call, then HTTP 503 |

### 4.4 Kafka: ordered, traced, never blocking

- The key is the server id, so all messages of one server go to the same partition **in order**.
- Each message uses the team's common envelope, with a `traceId` also copied in the `x-trace-id` header.
- The writer waits for Kafka's confirmation (`acks=all`, as in the contract) and retries up to 10 times. It is set
  explicitly, because `kafka-go` waits for no confirmation by default.
- Writing is asynchronous: with Kafka down, the simulation and gRPC go on, and errors are logged.
- A bad firewall command is logged and skipped; it never stops the consumer.

### 4.5 Surviving a restart without a database

The probe keeps everything in memory. Three mechanisms repair it after a restart:

1. **The fleet:** telemetry-app registers all servers again every 30 s (`FleetSyncService`). `RegisterServer` is
   idempotent, so repeating it is harmless.
2. **The blocked IPs:** at start, the probe reads `aegis.firewall.commands` **from the beginning**. Expired blocks are
   ignored; a block followed by its unblock ends unblocked, because both are in the same partition.
3. **The chaos ids:** they contain a random part, new at each start (`c-5ccf2795-1`). Before, a restarted probe counted
   again from `c-1`, so an old id stored in telemetry's database could designate a new chaos.

## 5. Configuration

| Variable | Default | Meaning |
|---|---|---|
| `PROBE_GRPC_ADDR` | `:50051` | gRPC address |
| `PROBE_HTTP_ADDR` | `:2112` | `/healthz` address |
| `KAFKA_BROKERS` | `localhost:9094` | `kafka:9092` in compose |
| `PROBE_TICK_MS` | `500` | period of the metrics (traffic is always a 1 s window) |
| `PROBE_SEED_SERVERS` | empty | servers to create without telemetry-app, e.g. `web-01,db-01` |

On the Java side, `aegis.probe.deadline-ms=3000` is the limit of each call.

Run it alone: `cd aegis-probe && go run ./cmd/probe`. With everything: `bash docs/demo/start-demo.sh start`.

## 6. Evaluation (measured, not estimated)

**The whole loop, live** (2026-12-26, all apps on one laptop, rule-based planner, approval given by a script).
Scenario "DDoS on web-01": 2 attackers, intensity 0.8.

| Moment | Time after the start of the chaos |
|---|---|
| web-01 DEGRADED (about 1640 req/s instead of about 120) | first reading, under 1 s |
| commander's incident is open | 5.9 s |
| plan approved | 7.0 s |
| both IPs blocked, **web-01 UP again at 125 req/s** | 8.0 s |
| incident RESOLVED, after commander checked the new metrics | 13.5 s |

The traffic went back to normal about **1 s after the approval**, while the chaos was still running: the block did it,
not the end of the attack.

**Weight of the program** (Docker image built on 2026-12-24):

| | aegis-probe (Go) | the project's Java images |
|---|---|---|
| Docker image | **26 MB** | 604 to 657 MB |

- Start: **0.19 to 0.26 s** from the container's start to "aegis-probe started" (3 runs).
- Memory: **about 4 MB** in a container with no servers and no Kafka; 25 MB for the process on Windows during the demo.

The Java apps do much more (database, security, REST), so this is not a language benchmark. It shows that adding a
second language costs the deployment almost nothing.

## 7. Observability

- `/healthz` on port 2112 answers 200 when the process is up.
- JSON logs. Each applied firewall command is logged with its `traceId`, so a block can be followed from shield to the
  probe.
- The state of the servers is visible through telemetry's REST API and the demo dashboard.

## 8. Tests

| Test | What it proves | Needs |
|---|---|---|
| `fleet_test.go` (12) | DDoS above the detection threshold and only on its target, one chaos per server, stop, expiry, isolation, restart, blocking (one server, all servers, expiry, unblock), chaos ids not reused | nothing |
| `firewall_test.go` (5) | block and unblock commands, permanent blocks, other events ignored, bad messages change nothing | nothing |
| `kafka_test.go` (1) | the publisher waits for Kafka's confirmation | nothing |
| `grpc_test.go` (1) | stopping an unknown chaos is a success | nothing |
| `GrpcProbeGatewayTest` (8, Java) | the mapping of requests and errors, probe down and deadline → 503 | nothing (gRPC in the test) |
| `RestartEndsChaosTest` (Java) | after a server restart, telemetry's stored chaos is closed too | Docker (Testcontainers) |
| `e2e_ddos.py` (CI) | the DDoS on the full Docker stack: detected, one incident, blocked, back to normal | Docker |

CI runs `go vet` and `go test -race`: the **race detector** reports unprotected access to shared memory in the code the
tests execute. Coverage: `fleet` 81.1 %, `api` 27.5 %, `dal` 5.6 %.

## 9. Limits (said honestly)

- **It is a simulation.** No real packet is sent; the numbers come from formulas chosen to look realistic.
- **No idempotent producer:** the contract asks for one, but the probe does not have it, so a retry can send a sample
  twice. shield-engine then counts its requests and its seconds twice, so the average rate does not double.
- **No circuit breaker or retry on the Java side**, although the contract planned both for the calls to Go. A deadline of 3 s
  protects the callers, and the registration of the fleet is repeated every 30 s.
- **One replica only**, because the state is in memory.
- **No authentication on gRPC**, and no TLS: the probe must stay on a private network.
- **No Prometheus `/metrics`** on the probe, although the contract planned it.
- **The messages sent to Kafka and most gRPC methods have no Go unit test.** Only the Java tests (against a fake probe) and the
  end-to-end run cover that part.
- **A chaos with a duration ends in the probe without telling telemetry.** The demo scenarios therefore run until they
  are stopped.
- Each start leaves one empty consumer group in Kafka, removed later by Kafka itself.
