package io.aegisops.core.infra;

import io.aegisops.core.infra.error.ValidationException;

import java.util.List;
import java.util.Set;

/** Small argument checks used in the compact constructors of the domain records. */
public final class Checks {

    private Checks() {
    }

    public static <T> T notNull(T value, String field) {
        if (value == null) {
            throw new ValidationException(field + " is required");
        }
        return value;
    }

    public static String notBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(field + " must not be blank");
        }
        return value;
    }

    public static double inRange(double value, double min, double max, String field) {
        if (Double.isNaN(value) || value < min || value > max) {
            throw new ValidationException(field + " must be between " + min + " and " + max + ", was " + value);
        }
        return value;
    }

    public static int notNegative(int value, String field) {
        if (value < 0) {
            throw new ValidationException(field + " must be >= 0, was " + value);
        }
        return value;
    }

    public static int positive(int value, String field) {
        if (value <= 0) {
            throw new ValidationException(field + " must be > 0, was " + value);
        }
        return value;
    }

    /**
     * Immutable copy of a list; {@code null} becomes an empty list. A {@code null} element is a 400
     * (plain {@link List#copyOf} would throw a NullPointerException, which becomes a 500).
     */
    public static <T> List<T> listOf(List<T> values, String field) {
        if (values == null) {
            return List.of();
        }
        for (T v : values) {
            notNull(v, field + " element");
        }
        return List.copyOf(values);
    }

    /** Same as {@link #listOf} for sets. */
    public static <T> Set<T> setOf(Set<T> values, String field) {
        if (values == null) {
            return Set.of();
        }
        for (T v : values) {
            notNull(v, field + " element");
        }
        return Set.copyOf(values);
    }

    /** Every element must be a valid IPv4 / IPv6 literal. */
    public static List<String> ipList(List<String> values, String field) {
        List<String> copy = listOf(values, field);
        for (String ip : copy) {
            isTrue(IpAddresses.isValid(ip), field + " contains an invalid IP address: " + ip);
        }
        return copy;
    }

    public static void isTrue(boolean condition, String message) {
        if (!condition) {
            throw new ValidationException(message);
        }
    }
}
