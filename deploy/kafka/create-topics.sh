#!/bin/sh
# Creates the AegisOps topics (section 7 of the plan). Format: name:partitions
set -e
BOOTSTRAP=kafka:9092

for spec in \
  aegis.telemetry.metrics:6 \
  aegis.telemetry.traffic:6 \
  aegis.chaos.lifecycle:3 \
  aegis.alerts.critical:3 \
  aegis.firewall.commands:3 \
  aegis.remediation.completed:3
do
  topic=$(echo "$spec" | cut -d: -f1)
  partitions=$(echo "$spec" | cut -d: -f2)
  # The topic and its dead-letter topic (<topic>.dlq, used after 3 failures).
  # The DLQ needs the SAME partition count: Spring's DeadLetterPublishingRecoverer writes a failed
  # record to the same partition number it came from.
  for t in "$topic" "$topic.dlq"; do
    /opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
      --topic "$t" --partitions "$partitions" --replication-factor 1
  done
done

/opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --list
