# Demo: the DDoS scenario, commander's part

> **Two demos.** This page is the *offline* one: commander alone, shield and telemetry simulated, the alert sent by a
> script. The **full chain** (probe → telemetry → shield-engine → shield → commander, real gRPC and Kafka, the LLM, and
> Grafana) is [FULL-CHAIN.md](FULL-CHAIN.md): `bash docs/demo/start-demo.sh build` then `start`.

What the jury sees: a DDoS alert arrives on Kafka, commander opens the incident, picks the runbook **RB-01 DDoS
mitigation**, proposes a plan (block each attacking IP, stop the attack, verify), and waits for a human because the
incident is CRITICAL and the rule-based plan's confidence (0.6) is below 0.7. The SRE approves it on the dashboard.

Here the alert is sent by `send-ddos-alert.ps1` in the **exact contract format** of shield-engine
(`events/examples/CriticalAnomalyDetectedEvent.json`); in the full chain shield-engine publishes it on
`aegis.alerts.critical` and commander reacts the same way. After approval the **saga** runs the steps (simulated here,
through shield-app and telemetry-app over gRPC in the full chain).

## 0. Before (once)

- Docker Desktop running.
- Port 5432 free: a PostgreSQL installed on Windows uses it. In an **administrator** PowerShell:
  `Stop-Service postgresql-x64-17` (or use another host port, see below).

## 1. Start the infrastructure (PostgreSQL + Kafka and its topics)

```powershell
cd C:\dev\AegisOps
docker compose -f deploy/docker-compose.yml up -d postgres kafka kafka-init
```

Wait until `docker compose -f deploy/docker-compose.yml ps` shows postgres and kafka `healthy`.

## 2. Build and start commander-app

```powershell
.\mvnw.cmd -pl apps/commander-app -am package -DskipTests
$env:AEGIS_JWT_SECRET = "<any random string of 32+ characters, the same one as shield-app if it runs>"
java -jar apps\commander-app\target\commander-app-0.0.1-SNAPSHOT.jar --aegis.demo.simulated-peers=true `
     --aegis.demo.local-login=true --aegis.demo.local-login-password=<a password of 12+ characters>
```

The REST API is protected by JWT (VIEWER reads, SRE approves, ADMIN creates runbooks). Normally the dashboard signs
in through shield-app (`POST /ui/login` → shield `/api/v1/auth/login`). Offline there is no shield, so
`--aegis.demo.local-login=true` lets commander itself sign in **one** demo user, `sre.demo` (role SRE), with the
password you choose (never commit it). The log says `DEMO MODE: local sign-in ... is ON`.

Add `--aegis.llm.ollama.enabled=true` to plan with the LLM (Ollama running with `llama3.2` and `nomic-embed-text`,
see [NicheIntegration-M3.md](../NicheIntegration-M3.md)); without it the rule-based planner is used.

`--aegis.demo.simulated-peers=true` is the **demo mode**: shield and telemetry are simulated (they only log
`[SIMULATED shield] block ...`), so the saga can run before their gRPC servers exist. Without it, an approved incident
stays REMEDIATING (the saga waits for the real shield / telemetry). Say it to the jury.

Ready when the log shows `Loaded 4 built-in runbook(s)` (first start only) and `Started CommanderApplication`.

## 3. Open the dashboard

http://localhost:8084/ and sign in as `sre.demo` (refreshes every 2 s while signed in). Also:
http://localhost:8084/actuator/health and http://localhost:8084/actuator/prometheus (open, for Prometheus).
The API without a token answers 401 (show it: `curl -i http://localhost:8084/api/v1/runbooks`).

## 4. Launch the DDoS attack (second terminal)

```powershell
.\docs\demo\send-ddos-alert.ps1
.\docs\demo\send-ddos-alert.ps1 -Server web-02 -Ips 198.51.100.4,198.51.100.5
```

Within a second the incident appears as **AWAITING APPROVAL**. Click it: runbook RB-01, root cause, the 5-step plan,
"rules (rule-based fallback) · confidence 0.6". Click **Approve the plan**: the incident goes to **REMEDIATING** and
the **saga** runs the steps live (RUNNING → DONE, one by one), checks the server 3 times (VERIFYING), and closes the
incident as **RESOLVED** in about 10 s. The **post-mortem** appears under the plan.

Restart the app while a saga is running: at startup it resumes the incident where it stopped (DONE steps are skipped).

## 5. Metrics in Grafana (optional)

```powershell
docker compose -f deploy/docker-compose.yml --profile monitoring up -d
```

http://localhost:3000 opens on **AegisOps overview**: incidents opened / closed by outcome, MTTR, plan latency of the LLM
vs the rules, fallbacks by reason, the circuit breaker state, JVM.

## 6. Show the error handling (optional)

```powershell
"web-01|this is not json" | docker exec -i aegisops-kafka-1 /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic aegis.alerts.critical --property parse.key=true --property "key.separator=|"
docker exec aegisops-kafka-1 /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic aegis.alerts.critical.dlq --from-beginning --timeout-ms 8000
```

The bad message lands in `aegis.alerts.critical.dlq`; commander keeps running.

## Reset the demo data / stop

```powershell
docker exec aegisops-postgres-1 psql -U aegis -d commander_db -c "TRUNCATE postmortem, ai_decision, remediation_step, incident;"
docker compose -f deploy/docker-compose.yml down        # keeps the data volume; add -v to delete everything
```

## If port 5432 must stay taken

Create a local file (not in the repo), e.g. `C:\dev\port-5433.override.yml`:

```yaml
services:
  postgres:
    ports: !override ["5433:5432"]
```

```powershell
docker compose -f deploy/docker-compose.yml -f C:\dev\port-5433.override.yml up -d postgres kafka kafka-init
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5433/commander_db"
java -jar apps\commander-app\target\commander-app-0.0.1-SNAPSHOT.jar
```
