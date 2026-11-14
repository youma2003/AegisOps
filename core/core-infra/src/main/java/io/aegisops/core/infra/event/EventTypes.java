package io.aegisops.core.infra.event;

import java.util.Set;

/** Values of {@code eventType} in the envelope. */
public final class EventTypes {

    public static final String TELEMETRY_METRIC = "TelemetryMetricEvent";
    public static final String TRAFFIC_SAMPLE = "TrafficSampleEvent";
    public static final String CHAOS_INJECTED = "ChaosInjectedEvent";
    public static final String CHAOS_STOPPED = "ChaosStoppedEvent";
    public static final String CRITICAL_ANOMALY_DETECTED = "CriticalAnomalyDetectedEvent";
    public static final String IP_BLOCKED = "IpBlockedEvent";
    public static final String IP_UNBLOCKED = "IpUnblockedEvent";
    public static final String AUTO_REMEDIATION_COMPLETED = "AutoRemediationCompletedEvent";

    public static final Set<String> ALL = Set.of(
            TELEMETRY_METRIC, TRAFFIC_SAMPLE, CHAOS_INJECTED, CHAOS_STOPPED,
            CRITICAL_ANOMALY_DETECTED, IP_BLOCKED, IP_UNBLOCKED, AUTO_REMEDIATION_COMPLETED);

    private EventTypes() {
    }
}
