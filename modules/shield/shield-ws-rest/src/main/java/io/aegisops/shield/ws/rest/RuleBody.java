package io.aegisops.shield.ws.rest;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.RuleRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/v1/rules} and {@code PUT /api/v1/rules/{id}}:
 * <pre>
 * {"metric":"RPS_PER_IP","operator":"GT","value":500,"windowS":5,"severity":"CRITICAL","anomalyType":"DDOS"}
 * </pre>
 * {@code enabled} is optional (true by default). The service checks the rest (e.g. a value that fits the metric).
 */
public record RuleBody(
        @NotNull Metric metric,
        @NotNull Operator operator,
        @NotNull Double value,
        @NotNull @Min(1) @Max(ThresholdRule.MAX_WINDOW_S) Integer windowS,
        @NotNull Severity severity,
        @NotNull AnomalyType anomalyType,
        Boolean enabled) {

    RuleRequest toRequest() {
        return new RuleRequest(metric, operator, value, windowS, severity, anomalyType,
                enabled == null || enabled);
    }
}
