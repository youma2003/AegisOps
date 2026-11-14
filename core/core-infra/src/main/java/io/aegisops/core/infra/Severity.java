package io.aegisops.core.infra;

/** Severity of an anomaly or incident. Same values as {@code Severity} in proto/aegisops/v1/common.proto. */
public enum Severity {
    LOW, MEDIUM, HIGH, CRITICAL;

    /** {@code true} if this severity is the same as or worse than {@code other}. */
    public boolean isAtLeast(Severity other) {
        return compareTo(other) >= 0;
    }
}
