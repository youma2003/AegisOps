package io.aegisops.shield.service.impl;

/** Values of {@code audit_entry.action} and the actors that are not users. */
public final class AuditActions {

    public static final String LOGIN = "LOGIN";
    public static final String LOGIN_FAILED = "LOGIN_FAILED";
    public static final String USER_CREATED = "USER_CREATED";
    public static final String USER_UPDATED = "USER_UPDATED";
    public static final String USER_PASSWORD_RESET = "USER_PASSWORD_RESET";

    public static final String RULE_CREATED = "RULE_CREATED";
    public static final String RULE_UPDATED = "RULE_UPDATED";
    public static final String RULE_DELETED = "RULE_DELETED";

    public static final String BLOCK_IP = "BLOCK_IP";
    public static final String UNBLOCK_IP = "UNBLOCK_IP";
    public static final String BLOCKS_EXPIRED = "BLOCKS_EXPIRED";

    public static final String ANOMALY_DETECTED = "ANOMALY_DETECTED";
    public static final String ANOMALY_RESOLVED = "ANOMALY_RESOLVED";

    public static final String CHAOS_INJECTED = "CHAOS_INJECTED";
    public static final String CHAOS_STOPPED = "CHAOS_STOPPED";

    /** Actor of everything the AI asks for (gRPC ShieldService). */
    public static final String AI_COMMANDER = "AI_COMMANDER";
    /** Actor of what shield does by itself (expiry, events read from Kafka). */
    public static final String SYSTEM = "SYSTEM";

    private AuditActions() {
    }
}
