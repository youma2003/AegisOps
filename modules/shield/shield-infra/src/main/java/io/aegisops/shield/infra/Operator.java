package io.aegisops.shield.infra;

/** Comparison of a threshold rule: greater than or lower than. */
public enum Operator {
    GT, LT;

    /** {@code true} if {@code observed} breaks {@code threshold}. */
    public boolean isBreached(double observed, double threshold) {
        return this == GT ? observed > threshold : observed < threshold;
    }
}
