package io.aegisops.shield.engine.detect;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/**
 * One threshold rule as shield-app sends it: "the average of {@code metric} over the last {@code windowS} seconds
 * is greater (GT) or lower (LT) than {@code value}" raises an anomaly of {@code anomalyType} and {@code severity}.
 */
public record Rule(String ruleId, EngineMetric metric, boolean greaterThan, double value, int windowS,
                   String severity, String anomalyType) {

    static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    static final Set<String> TYPES = Set.of("DDOS", "MEMORY_LEAK", "CPU_SATURATION", "LATENCY_DEGRADATION",
            "SERVER_DOWN");

    public Rule {
        if (ruleId == null || ruleId.isBlank()) {
            throw new IllegalArgumentException("ruleId is required");
        }
        Objects.requireNonNull(metric, "metric");
        if (windowS < 1 || windowS > 3600) {
            throw new IllegalArgumentException("windowS must be between 1 and 3600, was " + windowS);
        }
        if (!SEVERITIES.contains(severity)) {
            throw new IllegalArgumentException("unknown severity: " + severity);
        }
        if (!TYPES.contains(anomalyType)) {
            throw new IllegalArgumentException("unknown anomalyType: " + anomalyType);
        }
    }

    /** From the wire values; the operator is GT or LT. */
    public static Rule of(String ruleId, String metric, String operator, double value, int windowS, String severity,
                          String anomalyType) {
        boolean greaterThan = switch (operator == null ? "" : operator) {
            case "GT" -> true;
            case "LT" -> false;
            default -> throw new IllegalArgumentException("operator must be GT or LT, was " + operator);
        };
        return new Rule(ruleId, EngineMetric.fromWire(metric), greaterThan, value, windowS, severity, anomalyType);
    }

    Duration window() {
        return Duration.ofSeconds(windowS);
    }

    boolean breached(double observed) {
        return greaterThan ? observed > value : observed < value;
    }
}
