#!/usr/bin/env bash
# Phase 3 measure for M2: the same shield-engine on the JVM and as a GraalVM/Mandrel native executable.
# Builds both Docker images, starts each one 3 times and reports startup time (Quarkus' own "started in")
# and memory after startup (docker stats). Needs Docker; run from the repository root:
#     bash shield-engine/scripts/compare-jvm-native.sh
# Kafka does not need to be up: the engine starts without it (the connector keeps retrying in the background).
set -euo pipefail

RUNS=${RUNS:-3}

echo "== Building the JVM image"
./mvnw -B -q -ntp -pl shield-engine package -DskipTests
docker build -q -f shield-engine/src/main/docker/Dockerfile.jvm -t aegisops/shield-engine:jvm shield-engine >/dev/null

echo "== Building the native image (several minutes)"
./mvnw -B -q -ntp -pl shield-engine package -DskipTests -Dnative -Dquarkus.native.container-build=true
docker build -q -f shield-engine/src/main/docker/Dockerfile.native -t aegisops/shield-engine:native shield-engine >/dev/null

measure() {
  local tag=$1
  for i in $(seq 1 "$RUNS"); do
    local id
    id=$(docker run -d -e KAFKA_BOOTSTRAP_SERVERS=localhost:1 "aegisops/shield-engine:$tag")
    local started=""
    for _ in $(seq 1 60); do
      started=$(docker logs "$id" 2>&1 | grep -o 'started in [0-9.]*s' | head -1 || true)
      [ -n "$started" ] && break
      sleep 0.5
    done
    sleep 2
    local mem
    mem=$(docker stats --no-stream --format '{{.MemUsage}}' "$id" | cut -d/ -f1)
    echo "$tag run $i: ${started:-did not start}, memory $mem"
    docker rm -f "$id" >/dev/null
  done
}

echo "== Image sizes"
docker images --format '{{.Repository}}:{{.Tag}} {{.Size}}' | grep 'aegisops/shield-engine'
echo "== JVM"
measure jvm
echo "== Native"
measure native
