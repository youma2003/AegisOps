package io.aegisops.shield.infra;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;

import java.util.UUID;

/**
 * A detection rule pushed to the Quarkus engine (table threshold_rule, message ThresholdRule in shield_engine.proto).
 * Example: rps_per_ip GT 500 over 5 s, CRITICAL, DDOS.
 *
 * @param windowS sliding window length in seconds
 */
public record ThresholdRule(
        UUID id,
        Metric metric,
        Operator operator,
        double value,
        int windowS,
        Severity severity,
        AnomalyType anomalyType,
        boolean enabled) {

    /**
     * The longest window shield-engine accepts (its Rule record). It refuses the whole rule set when one rule is
     * longer, so shield must never let such a rule in.
     */
    public static final int MAX_WINDOW_S = 3600;

    public ThresholdRule {
        Checks.notNull(id, "id");
        Checks.notNull(metric, "metric");
        Checks.notNull(operator, "operator");
        Checks.isTrue(Double.isFinite(value), "value must be a number");
        Checks.positive(windowS, "windowS");
        Checks.notNull(severity, "severity");
        Checks.notNull(anomalyType, "anomalyType");
    }

    /** {@code true} if the rule is on and {@code observed} breaks it. */
    public boolean isBreachedBy(double observed) {
        return enabled && operator.isBreached(observed, value);
    }
}
