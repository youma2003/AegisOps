package io.aegisops.shield.engine.detect;

import java.time.Instant;
import java.util.List;

/** An anomaly found by the detector: the payload of CriticalAnomalyDetectedEvent, plus the trace to continue. */
public record Detection(String anomalyId, String serverId, String anomalyType, String severity, Instant detectedAt,
                        String ruleId, String metric, double observedValue, double threshold, Integer windowSeconds,
                        List<String> suspectIps, String traceId) {
}
