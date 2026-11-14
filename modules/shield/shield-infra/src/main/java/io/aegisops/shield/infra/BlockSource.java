package io.aegisops.shield.infra;

/** Who asked for a block (column blocked_ip.source). */
public enum BlockSource {
    /** An admin, through the REST API. */
    MANUAL,
    /** The AI commander, through gRPC BlockIp. */
    AI;

    /** Value of {@code blockedBy} in IpBlockedEvent. */
    public String blockedBy() {
        return this == AI ? "AI_COMMANDER" : "ADMIN";
    }
}
