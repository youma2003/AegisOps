# DDoS demo: the whole chain on one laptop (M1 + M2 + M3)

Commander alone, with a simulated alert: see [README.md](README.md). This page runs the real chain.

A live DDoS on `web-01`, detected and remediated by the three modules, shown on one page:

```
① Probe + telemetry (M1) → ② Shield detection (M2) → ③ Commander decides (M3) → ④ Actions
   web-01 DEGRADED           ALERT 565 req/s > 500       incident, plan RB-01        BLOCK_IP ×2, STOP_CHAOS, VERIFY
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
3. creates the DDoS rule `rps_per_ip > 500 over 10 s` in shield if it is missing.

Logs go to `~/aegis-demo-logs/<app>.log`. Other commands: `status` lists what is listening; `stop` stops the apps
(Docker keeps running).

## The demo (about 1 minute)

1. **Fleet healthy**: 4 servers, live metrics from the Go probe.
2. **▶ Start** on *DDoS on web-01* → web-01 turns **DEGRADED** (~1800 req/s, CPU ~70 %).
3. About 6 s later, **② shield** raises *ALERT DDOS*: it names the 2 attacking IPs.
4. **③ commander** opens an incident and proposes runbook RB-01, at 60 % confidence: the AI proposes, a human approves.
5. **✔ Approve plan** → **④** `BLOCK_IP` ×2, `STOP_CHAOS`, `VERIFY` turn ✅ → web-01 is **UP** → **RESOLVED** (~15 s).
6. To replay: **↺ Reset fleet**. It stops all chaos, reintegrates or restarts servers, and **empties the blocklist**.

## When something goes wrong

| Symptom | Cause → fix |
|---|---|
| A Spring app fails: PostgreSQL authentication error | Another PostgreSQL (a Windows service) owns 5432 and the forwarder is not running → `start` starts it; or set `AEGIS_DB_PORT=5432` if nothing else uses 5432 |
| Start → web-01 DEGRADED, but no alert | The attackers are still on shield's blocklist (shield ignores blocked IPs) → **↺ Reset fleet**, then Start again. The page says so in stage ② |
| commander-app: *required a single bean, but 2 were found* (ManagedChannel) | Built without the telemetry-service-grpc-cli fix → pull main, `build` again |
| gRPC calls fail with UNAUTHENTICATED | The apps do not share the same `AEGIS_INTERNAL_TOKEN` (the script sets `local-demo-token` for all) |
| shield-engine: *Couldn't resolve server kafka:9092* | It read the repo's `.env` (meant for docker compose) → the script sets `KAFKA_BOOTSTRAP_SERVERS=localhost:9094`, which wins |
| Cannot log in to shield-app as admin | `~/shield-local.env` does not hold the password shield-app was **first** started with |
| An app hangs or throws `ClassNotFoundException` after a build | The build overwrote the jar of the running app → `stop`, `start` |

To run another build of one app (for example a backup jar), point the script at it: `COMMANDER_JAR=/path/to.jar`,
also `TELEMETRY_JAR`, `SHIELD_APP_JAR`, `ENGINE_JAR`.

## Known limit (next step for M1)

`BLOCK_IP` is recorded by shield, but the probe does not consume `aegis.firewall.commands` yet, so a blocked IP still
sends traffic. web-01 recovers because of `STOP_CHAOS`. When the probe drops blocked IPs, blocking alone will end the
attack, as it would in real life.
