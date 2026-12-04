package io.aegisops.shield.service.impl;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AuditDetailsTest {

    @Test
    void writesStringsNumbersBooleansAndNull() {
        String json = AuditDetails.with("ip", "203.0.113.7")
                .and("ttl", 60)
                .and("enabled", true)
                .and("incidentId", null)
                .and("at", Instant.parse("2026-11-09T14:00:00Z"))
                .json();

        assertThat(json).isEqualTo(
                "{\"ip\": \"203.0.113.7\", \"ttl\": 60, \"enabled\": true, \"incidentId\": null, "
                        + "\"at\": \"2026-11-09T14:00:00Z\"}");
    }

    @Test
    void escapesWhatWouldBreakTheJson() {
        String json = AuditDetails.with("reason", "say \"hi\"\\ \n\t" + (char) 1).json();

        assertThat(json).isEqualTo("{\"reason\": \"say \\\"hi\\\"\\\\ \\n\\t\\u0001\"}");
    }
}
