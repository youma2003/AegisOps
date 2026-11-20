package io.aegisops.shield.service.api;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;

/**
 * What a user sends to create or update a detection rule.
 * Same fields as {@link io.aegisops.shield.infra.ThresholdRule} but without the id: shield chooses the id itself.
 *
 * @param windowS sliding window length in seconds
 */
public record RuleRequest(
        Metric metric,
        Operator operator,
        double value,
        int windowS,
        Severity severity,
        AnomalyType anomalyType,
        boolean enabled) {
}
