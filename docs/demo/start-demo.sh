#!/usr/bin/env bash
# AegisOps DDoS demo: starts the whole chain on one Windows laptop (Git Bash). See docs/demo/FULL-CHAIN.md.
#
#   docs/demo/start-demo.sh build    build the 4 apps once (never while they run: it overwrites their jars)
#   docs/demo/start-demo.sh start    infra + probe + telemetry + shield-engine + shield-app + commander + dashboard
#   docs/demo/start-demo.sh status   what is listening
#   docs/demo/start-demo.sh stop     stop everything this script started (Docker keeps running)
#
# Environment (optional):
#   SHIELD_ENV       file with AEGIS_ADMIN_PASSWORD and AEGIS_JWT_SECRET for shield-app   (default ~/shield-local.env)
#   AEGIS_DB_PORT    5433 (default): through the aegis-pg-5433 forwarder, because a Windows PostgreSQL service
#                    also listens on 5432; set 5432 when nothing else uses that port
#   DEMO_LOGS        where the app logs go (default ~/aegis-demo-logs)
#   TELEMETRY_JAR, SHIELD_APP_JAR, ENGINE_JAR, COMMANDER_JAR   run another build of an app (e.g. a backup jar)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
SHIELD_ENV="${SHIELD_ENV:-$HOME/shield-local.env}"
DB_PORT="${AEGIS_DB_PORT:-5433}"
LOGS="${DEMO_LOGS:-$HOME/aegis-demo-logs}"
TELEMETRY_JAR="${TELEMETRY_JAR:-apps/telemetry-app/target/telemetry-app-0.0.1-SNAPSHOT.jar}"
SHIELD_APP_JAR="${SHIELD_APP_JAR:-apps/shield-app/target/shield-app-0.0.1-SNAPSHOT.jar}"
ENGINE_JAR="${ENGINE_JAR:-shield-engine/target/quarkus-app/quarkus-run.jar}"
COMMANDER_JAR="${COMMANDER_JAR:-apps/commander-app/target/commander-app-0.0.1-SNAPSHOT.jar}"
PROBE_EXE="aegis-probe/bin/probe.exe"
# Shared x-internal-token between the apps. LOCAL DEMO value only, never used outside a laptop.
export AEGIS_INTERNAL_TOKEN="${AEGIS_INTERNAL_TOKEN:-local-demo-token}"
# The apps run on the host, so Kafka is localhost:9094. Set explicitly: the repo's .env (for docker compose) says
# kafka:9092, and Quarkus (shield-engine) reads .env from its working folder; a real env var wins over it.
export KAFKA_BOOTSTRAP_SERVERS=localhost:9094

#        name          port   ready check
APPS=("probe          50051  tcp"
      "telemetry-app  8081   http://localhost:8081/actuator/health"
      "shield-engine  8083   tcp"
      "shield-app     8082   http://localhost:8082/actuator/health"
      "commander-app  8084   http://localhost:8084/actuator/health"
      "dashboard      8090   http://localhost:8090/")

say()  { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
ok()   { printf '    \033[32m✔\033[0m %s\n' "$*"; }
die()  { printf '\033[31m✖ %s\033[0m\n' "$*" >&2; exit 1; }

# Windows PID listening on a TCP port (empty if none)
pid_on() { netstat -ano | awk -v p=":$1" '$2 ~ p"$" && $4 == "LISTENING" {print $5; exit}'; }

wait_ready() {  # name port check timeout_s
  local name=$1 port=$2 check=$3 t=${4:-90}
  for ((i = 0; i < t; i++)); do
    if [[ $check == tcp ]]; then [[ -n "$(pid_on "$port")" ]] && { ok "$name on :$port"; return; }
    elif curl -sf -m 2 -o /dev/null "$check"; then ok "$name on :$port"; return; fi
    sleep 1
  done
  die "$name did not start within ${t}s: see $LOGS/$name.log"
}

launch() {  # name port check command...
  local name=$1 port=$2 check=$3; shift 3
  if [[ -n "$(pid_on "$port")" ]]; then ok "$name already running on :$port"; return; fi
  nohup "$@" > "$LOGS/$name.log" 2>&1 &
  wait_ready "$name" "$port" "$check"
}

build() {
  for p in 8081 8082 8083 8084; do [[ -z "$(pid_on $p)" ]] || die "an app is running on :$p: run '$0 stop' first"; done
  say "Building telemetry-app, shield-app, shield-engine, commander-app"
  ./mvnw -B -ntp -q -pl apps/telemetry-app,apps/shield-app,apps/commander-app,shield-engine -am package -DskipTests
  if command -v go >/dev/null; then say "Building the Go probe"; (cd aegis-probe && go build -o bin/probe.exe ./cmd/probe); fi
  ok "build done"
}

ensure_ddos_rule() {
  local token
  token=$(curl -s -m 5 -H 'Content-Type: application/json' \
      -d "$(python -I -c 'import json,os; print(json.dumps({"username": os.environ.get("AEGIS_ADMIN_USERNAME", "admin"), "password": os.environ["AEGIS_ADMIN_PASSWORD"]}))')" \
      http://localhost:8082/api/v1/auth/login | python -I -c 'import json,sys; print(json.load(sys.stdin).get("token", ""))') \
    || true
  [[ -n "$token" ]] || die "cannot log in to shield-app as admin: is AEGIS_ADMIN_PASSWORD in $SHIELD_ENV the one shield-app was first started with?"
  if curl -s -m 5 -H "Authorization: Bearer $token" http://localhost:8082/api/v1/rules | grep -q '"anomalyType":"DDOS"'; then
    ok "DDoS detection rule present"
  else
    curl -s -m 5 -o /dev/null -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
      -d '{"metric":"RPS_PER_IP","operator":"GT","value":500,"windowS":10,"severity":"CRITICAL","anomalyType":"DDOS"}' \
      http://localhost:8082/api/v1/rules
    ok "DDoS detection rule created: rps_per_ip > 500 over 10 s"
  fi
}

start() {
  for f in "$TELEMETRY_JAR" "$SHIELD_APP_JAR" "$ENGINE_JAR" "$COMMANDER_JAR" "$PROBE_EXE"; do
    [[ -f $f ]] || die "missing $f: run '$0 build' first"
  done
  [[ -f $SHIELD_ENV ]] || die "missing $SHIELD_ENV (AEGIS_ADMIN_PASSWORD=..., AEGIS_JWT_SECRET=...): see README"
  set -a; . "$SHIELD_ENV"; set +a
  [[ -n "${AEGIS_ADMIN_PASSWORD:-}" && -n "${AEGIS_JWT_SECRET:-}" ]] || die "$SHIELD_ENV must set AEGIS_ADMIN_PASSWORD and AEGIS_JWT_SECRET"
  mkdir -p "$LOGS"
  docker info >/dev/null 2>&1 || die "Docker is not running: start Docker Desktop"

  say "Infrastructure: PostgreSQL + Kafka"
  docker compose -f deploy/docker-compose.yml up -d postgres kafka kafka-init >/dev/null 2>&1
  for ((i = 0; i < 60; i++)); do
    [[ $(docker inspect -f '{{.State.Health.Status}}' aegisops-postgres-1 2>/dev/null) == healthy &&
       $(docker inspect -f '{{.State.Health.Status}}' aegisops-kafka-1 2>/dev/null) == healthy ]] && break
    sleep 2
  done
  ok "postgres + kafka healthy"
  if [[ $DB_PORT == 5433 ]]; then
    docker start aegis-pg-5433 >/dev/null 2>&1 ||
      docker run -d --name aegis-pg-5433 --network aegisops_default -p 5433:5432 alpine/socat \
        tcp-listen:5432,fork,reuseaddr tcp-connect:postgres:5432 >/dev/null
    ok "forwarder localhost:5433 -> postgres"
  fi
  local db="jdbc:postgresql://localhost:$DB_PORT"

  say "Apps (logs in $LOGS)"
  launch probe 50051 tcp bash -c "cd aegis-probe && exec ./bin/probe.exe"
  launch telemetry-app 8081 http://localhost:8081/actuator/health \
    env SPRING_DATASOURCE_URL="$db/telemetry_db" java -jar "$TELEMETRY_JAR"
  launch shield-engine 8083 tcp java -jar "$ENGINE_JAR"
  launch shield-app 8082 http://localhost:8082/actuator/health \
    env SPRING_DATASOURCE_URL="$db/shield_db" java -jar "$SHIELD_APP_JAR"
  ensure_ddos_rule
  launch commander-app 8084 http://localhost:8084/actuator/health \
    env SPRING_DATASOURCE_URL="$db/commander_db" java -jar "$COMMANDER_JAR" \
      --aegis.grpc.internal-token="$AEGIS_INTERNAL_TOKEN" \
      --aegisops.shield.client.address=localhost:9192 \
      --aegisops.shield.client.internal-token="$AEGIS_INTERNAL_TOKEN"
  launch dashboard 8090 http://localhost:8090/ python -I docs/demo/demo_proxy.py

  say "Ready: open http://localhost:8090 and press '↺ Reset fleet' before the audience arrives"
}

status() {
  for a in "${APPS[@]}"; do
    read -r name port _ <<< "$a"
    if [[ -n "$(pid_on "$port")" ]]; then ok "$name :$port"; else printf '    \033[31m✖\033[0m %s :%s\n' "$name" "$port"; fi
  done
}

stop() {
  say "Stopping the apps (Docker keeps running)"
  for a in "${APPS[@]}"; do
    read -r name port _ <<< "$a"
    local pid; pid=$(pid_on "$port")
    if [[ -n $pid ]]; then taskkill //PID "$pid" //F >/dev/null 2>&1 && ok "$name stopped"; fi
  done
}

case "${1:-}" in
  build) build ;;
  start) start ;;
  status) status ;;
  stop) stop ;;
  *) echo "usage: $0 build|start|status|stop"; exit 1 ;;
esac
