package io.aegisops.commander.infra.event;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;

import java.time.Instant;
import java.util.List;

/**
 * Commander's view of CriticalAnomalyDetectedEvent (aegis.alerts.critical), the event that opens an incident.
 *
 * <p>Shield has its own record for the same event. Each consumer keeps its own copy because a module's
 * infra may not depend on another module (apex to apex only).
 *
 * <p>The event has more fields than this record (ruleId, windowSeconds...). The Kafka JSON deserializer in
 * commander-ws-kafka must be configured to ignore unknown properties, or every alert fails to parse.
 */
public record AnomalyAlert(
        String anomalyId,
        String serverId,
        AnomalyType anomalyType,
        Severity severity,
        Instant detectedAt,
        String metric,
        double observedValue,
        double threshold,
        List<String> suspectIps) {

    public AnomalyAlert {
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notBlank(serverId, "serverId");
        Checks.notNull(anomalyType, "anomalyType");
        Checks.notNull(severity, "severity");
        Checks.notNull(detectedAt, "detectedAt");
        suspectIps = Checks.ipList(suspectIps, "suspectIps");
    }
}
