package io.aegisops.core.infra;

/**
 * Kind of anomaly detected by the shield engine.
 * Used by shield (detection) and commander (incidents), so it lives in the shared foundation.
 * Same values as {@code anomalyType} in events/schemas/critical-anomaly.schema.json.
 */
public enum AnomalyType {
    DDOS, MEMORY_LEAK, CPU_SATURATION, LATENCY_DEGRADATION, SERVER_DOWN
}
