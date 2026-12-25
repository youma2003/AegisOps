# DDoS demo: the whole chain on one laptop (M1 + M2 + M3)

Commander alone, with a simulated alert: see [README.md](README.md). This page runs the real chain.

A live DDoS on `web-01`, detected and remediated by the three modules, shown on one page:

```
① Probe + telemetry (M1) → ② Shield detection (M2) → ③ Commander decides (M3) → ④ Actions
   web-01 DEGRADED           ALERT 565 req/s > 500       incident, plan RB-01        BLOCK_IP ×2, STOP_CHAOS, VERIFY
   ▲                                                                                  │
   └──────────── the probe drops the blocked IPs' traffic (aegis.firewall.commands) ◄─┘
```

| File | What it is |
|---|---|
| `start-demo.sh` | Builds, starts, checks and stops everything (Git Bash on Windows) |
| `dashboard.html` | The live page: pipeline, fleet with 60 s charts, chaos buttons, shield panel, incident + history, timeline |
| `demo_proxy.py` | Serves the page on `127.0.0.1:8090` and forwards its calls to the 3 apps, adding the API key and shield's JWT server-side |

Demo tooling only: it is outside the pyramid and uses nothing but the apps' public REST APIs.

## Prerequisites

- Docker Desktop running, Java 21, Python 3, Git Bash. Go only to rebuild the probe.
- The 3 module PRs merged into `main`: commander-app needs `telemetry-service-grpc-cli` and `shield-service-grpc-cli`.

### One time: shield's admin secrets

shield-app creates its `admin` user **the first time it starts**, with the password it is given. Keep that password in
a file **outside the repo** (default `~/shield-local.env`):

```bash
AEGIS_ADMIN_PASSWORD=<choose one; must stay the same once shield_db exists>
AEGIS_JWT_SECRET=<at least 32 random bytes, e.g. output of: python -c "import secrets; print(secrets.token_hex(32))">
```

The script and the dashboard read it from there. It is never committed.

## Run it

```bash
docs/demo/start-demo.sh build     # once, after pulling main. NEVER while the apps run: it overwrites their jars
docs/demo/start-demo.sh start     # about 1 minute
```

Then open **http://localhost:8090**. Check that the 3 dots (telemetry, shield, commander) are green, and press
**↺ Reset fleet**.

`start` does, in order:
1. starts PostgreSQL + Kafka (docker compose) and the `localhost:5433 → postgres` forwarder;
2. starts probe → telemetry-app → shield-engine → shield-app → commander-app → dashboard, each waiting for the previous one;
3. checks that shield has a DDoS rule. A new `shield_db` gets one from shield's default rules (Flyway V5); on an older
   database the script creates `rps_per_ip > 500 over 10 s`.

The probe reads `aegis.firewall.commands` **from the beginning** at every start, so it gets back the blocks that are
still running (see [How blocking works](#how-blocking-works)).

Logs go to `~/aegis-demo-logs/<app>.log`. Other commands: `status` lists what is listening; `stop` stops the apps
(Docker keeps running).

## The demo (about 1 minute)

1. **Fleet healthy**: 4 servers, live metrics from the Go probe.
2. **▶ Start** on *DDoS on web-01* → web-01 turns **DEGRADED** (~1800 req/s, CPU ~70 %).
3. About 6 s later, **② shield** raises *ALERT DDOS*: it names the 2 attacking IPs.
4. **③ commander** opens an incident and proposes runbook RB-01, at 60 % confidence: the AI proposes, a human approves.
5. **✔ Approve plan** → **④** `BLOCK_IP` ×2: the probe drops the attackers' traffic within a second (web-01 back to
   ~110 req/s), then `STOP_CHAOS` and `VERIFY` turn ✅ → web-01 is **UP** → **RESOLVED** (~12 s).
6. To replay: **↺ Reset fleet**. It stops all chaos, reintegrates or restarts servers, and **empties the blocklist**.

## When something goes wrong

| Symptom | Cause → fix |
|---|---|
| A Spring app fails: PostgreSQL authentication error | Another PostgreSQL (a Windows service) owns 5432 and the forwarder is not running → `start` starts it; or set `AEGIS_DB_PORT=5432` if nothing else uses 5432 |
| Start → web-01 stays UP, no alert | The attackers are still blocked (shield blocks for 1 h): the probe drops their traffic, so there is no attack to see → **↺ Reset fleet**, then Start again. The page says so in stage ② |
| An IP is blocked although shield's blocklist is empty | A block was published to `aegis.firewall.commands` by hand (a test): the probe replays it at every start → publish the matching `IpUnblockedEvent` (same `ip` and `serverId`) |
| commander-app: *required a single bean, but 2 were found* (ManagedChannel) | Built without the telemetry-service-grpc-cli fix → pull main, `build` again |
| gRPC calls fail with UNAUTHENTICATED | The apps do not share the same `AEGIS_INTERNAL_TOKEN` (the script sets `local-demo-token` for all) |
| shield-engine: *Couldn't resolve server kafka:9092* | It read the repo's `.env` (meant for docker compose) → the script sets `KAFKA_BOOTSTRAP_SERVERS=localhost:9094`, which wins |
| Cannot log in to shield-app as admin | `~/shield-local.env` does not hold the password shield-app was **first** started with |
| An app hangs or throws `ClassNotFoundException` after a build | The build overwrote the jar of the running app → `stop`, `start` |

To run another build of one app (for example a backup jar), point the script at it: `COMMANDER_JAR=/path/to.jar`,
also `TELEMETRY_JAR`, `SHIELD_APP_JAR`, `ENGINE_JAR`.

## How blocking works

1. Commander's `BLOCK_IP` step asks shield (gRPC). Shield stores the block (1 h) and publishes `IpBlockedEvent` on
   `aegis.firewall.commands`, with key = the server id (`*` for every server).
2. The probe consumes that topic and drops the IP's requests: they no longer appear in web-01's traffic, and the
   DDoS load on CPU, latency and errors shrinks with the share of attackers still getting through.
3. `IpUnblockedEvent` (an admin unblocks, **↺ Reset fleet**, or the block expires) lets the IP back in.

The probe keeps its blocklist in memory. At each start it reads the topic from the beginning with a fresh consumer
group and replays every block and unblock. A block and its unblock share one key, so one partition, so they are
replayed in order. Expired blocks are ignored.

Checked live on 24 December: blocks applied 0.2 s before `ChaosStoppedEvent`, attacker traffic at 0 from the next
second.

## Closing the loop and who may approve

- When the incident ends, commander publishes `AutoRemediationCompletedEvent` on `aegis.remediation.completed`; shield
  closes the anomaly of a `RESOLVED` incident (`resolvedAt` set). Checked live on 24 December: incident `RESOLVED`
  13 s after the attack started, anomaly closed 0.1 s later.
- Commander's API needs a JWT signed by shield (core-ws, same `AEGIS_JWT_SECRET`): VIEWER reads, SRE approves or
  rejects, ADMIN creates runbooks. The dashboard proxy sends shield's admin token, so **Approve plan** is recorded as
  approved by `admin`. Commander's own page (http://localhost:8084) asks for a shield account.

## With the AI planner and Grafana

```bash
ollama pull llama3.2 && ollama pull nomic-embed-text                 # once
AEGIS_LLM_ENABLED=true docs/demo/start-demo.sh start                  # commander plans with the LLM
docker compose -f deploy/docker-compose.yml --profile monitoring up -d   # Prometheus :9090, Grafana :3000
```

commander loads both models in the background at start-up (`LLM warm-up done in 12 s`). Checked live on 24 December:
DDoS → plan by **llama3.2** in 2 to 8 s, RB-01 with both attacker IPs, confidence 0.95 → **no approval needed**
(≥ 0.7) → RESOLVED in 14 s, anomaly closed. A latency alert with no runbook: the model proposed RB-04, **PlanGuard
refused it** (`runbook RB-04 is for [SERVER_DOWN], not LATENCY_DEGRADATION`), the rules escalated it to a human.
Grafana (**AegisOps overview**) shows both incidents, the MTTR, the LLM latency and `invalid-plan` = 1.
Without Ollama, or if it is slow, everything works as above with the rule-based plan (60 %, approval needed).

## Known limits

- The plan still ends with `STOP_CHAOS`, so in this demo blocking and stopping happen within a second of each other.
  To see blocking alone end the attack, block both attackers with shield's `POST /api/v1/blocklist` (admin JWT)
  while the DDoS runs, without approving the plan.
