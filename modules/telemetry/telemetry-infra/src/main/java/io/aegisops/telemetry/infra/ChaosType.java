package io.aegisops.telemetry.infra;

/** Kind of chaos the Go probe can inject. Same values as {@code ChaosType} in probe.proto. */
public enum ChaosType {
    CPU_SPIKE, MEMORY_LEAK, LATENCY_INJECTION, DDOS_FLOOD, CRASH;

    /** Only a DDoS flood comes with attacker IPs. */
    public boolean usesAttackerIps() {
        return this == DDOS_FLOOD;
    }
}
