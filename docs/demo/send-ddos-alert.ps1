# Sends a DDoS alert on aegis.alerts.critical, exactly as shield-engine will (contract:
# events/schemas/critical-anomaly.schema.json in the envelope of envelope.schema.json; key = serverId).
# Each run uses a new anomalyId, so each run opens a new incident.
#
#   .\docs\demo\send-ddos-alert.ps1
#   .\docs\demo\send-ddos-alert.ps1 -Server web-02 -Ips 198.51.100.4,198.51.100.5
#
# Needs the Kafka container of deploy/docker-compose.yml (aegisops-kafka-1) with its topics (kafka-init).
param(
    [string]   $Server = "web-01",
    [string[]] $Ips = @("203.0.113.7", "203.0.113.8", "203.0.113.9"),
    [string]   $Container = "aegisops-kafka-1"
)

$now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ss.fffZ")
$anomalyId = "an-" + (Get-Random -Minimum 10000 -Maximum 99999)
$traceId = -join ((1..12) | ForEach-Object { '{0:x}' -f (Get-Random -Maximum 16) })

$event = [ordered]@{
    eventId    = [guid]::NewGuid().ToString()
    eventType  = "CriticalAnomalyDetectedEvent"
    version    = 1
    occurredAt = $now
    traceId    = $traceId
    source     = "shield-engine"
    payload    = [ordered]@{
        anomalyId     = $anomalyId
        serverId      = $Server
        anomalyType   = "DDOS"
        severity      = "CRITICAL"
        detectedAt    = $now
        ruleId        = "r-rps-ip"
        metric        = "rps_per_ip"
        observedValue = 2400
        threshold     = 500
        windowSeconds = 5
        suspectIps    = @($Ips)
    }
}
$json = $event | ConvertTo-Json -Compress -Depth 5

# One line "key|value": the key is the serverId (contract rule), so one server's events stay in order.
"$Server|$json" | docker exec -i $Container /opt/kafka/bin/kafka-console-producer.sh `
    --bootstrap-server localhost:9092 --topic aegis.alerts.critical `
    --property parse.key=true --property "key.separator=|"

if ($LASTEXITCODE -eq 0) {
    Write-Host "DDoS alert $anomalyId sent: $Server attacked by $($Ips -join ', ') (traceId $traceId)"
} else {
    Write-Host "Could not send the alert: is Docker running, and is $Container up? (docker compose -f deploy/docker-compose.yml up -d)"
}
