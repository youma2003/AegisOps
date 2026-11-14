package io.aegisops.core.infra.event;

/** Kafka topics ({@code aegis.<domain>.<name>}). The record key is always the serverId. */
public final class Topics {

    public static final String TELEMETRY_METRICS = "aegis.telemetry.metrics";
    public static final String TELEMETRY_TRAFFIC = "aegis.telemetry.traffic";
    public static final String CHAOS_LIFECYCLE = "aegis.chaos.lifecycle";
    public static final String ALERTS_CRITICAL = "aegis.alerts.critical";
    public static final String FIREWALL_COMMANDS = "aegis.firewall.commands";
    public static final String REMEDIATION_COMPLETED = "aegis.remediation.completed";

    /** Suffix of the dead-letter topic, used after 3 failures. */
    public static final String DLQ_SUFFIX = ".dlq";

    private Topics() {
    }

    public static String dlq(String topic) {
        return topic + DLQ_SUFFIX;
    }
}
