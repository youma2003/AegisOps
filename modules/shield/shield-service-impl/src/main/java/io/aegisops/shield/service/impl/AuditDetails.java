package io.aegisops.shield.service.impl;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the small JSON object stored in {@code audit_entry.details}, e.g.
 * {@code AuditDetails.with("serverId", "web-01").and("ttlMinutes", 60).json()}.
 * Values are written as JSON strings, numbers, booleans or null; anything else as its {@code toString()}.
 */
public final class AuditDetails {

    private final Map<String, Object> values = new LinkedHashMap<>();

    private AuditDetails() {
    }

    public static AuditDetails with(String key, Object value) {
        return new AuditDetails().and(key, value);
    }

    public AuditDetails and(String key, Object value) {
        values.put(key, value);
        return this;
    }

    public String json() {
        StringBuilder sb = new StringBuilder("{");
        values.forEach((key, value) -> {
            if (sb.length() > 1) {
                sb.append(", ");
            }
            string(sb, key);
            sb.append(": ");
            if (value == null) {
                sb.append("null");
            } else if (value instanceof Number || value instanceof Boolean) {
                sb.append(value);
            } else {
                string(sb, value.toString());
            }
        });
        return sb.append('}').toString();
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
