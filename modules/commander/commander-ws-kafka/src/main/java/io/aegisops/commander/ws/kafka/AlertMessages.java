package io.aegisops.commander.ws.kafka;

import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.core.infra.event.EventTypes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads a message of aegis.alerts.critical (events/schemas/critical-anomaly.schema.json, inside the envelope of
 * envelope.schema.json) into commander's {@link AnomalyAlert}. Unknown fields (ruleId, windowSeconds...) are ignored.
 */
final class AlertMessages {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** An alert with the envelope's trace id, so the logs of the incident carry it. */
    record Received(String traceId, AnomalyAlert alert) {
    }

    private AlertMessages() {
    }

    /**
     * @return the alert, or empty if the message is another event type (nothing for commander)
     * @throws ValidationException if the message is not valid JSON or breaks the contract (it then goes to the .dlq)
     */
    static Optional<Received> parse(String json) {
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (JacksonException e) {
            throw new ValidationException("Message is not valid JSON: " + e.getOriginalMessage());
        }
        if (!EventTypes.CRITICAL_ANOMALY_DETECTED.equals(text(root, "eventType"))) {
            return Optional.empty();
        }
        JsonNode payload = root.path("payload");
        Checks.isTrue(payload.isObject(), "payload is missing");
        try {
            AnomalyAlert alert = new AnomalyAlert(
                    text(payload, "anomalyId"),
                    text(payload, "serverId"),
                    AnomalyType.valueOf(required(payload, "anomalyType")),
                    Severity.valueOf(required(payload, "severity")),
                    Instant.parse(required(payload, "detectedAt")),
                    text(payload, "metric"),
                    payload.path("observedValue").asDouble(),
                    payload.path("threshold").asDouble(),
                    ips(payload.path("suspectIps")));
            return Optional.of(new Received(text(root, "traceId"), alert));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new ValidationException("Invalid alert payload: " + e.getMessage());
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static String required(JsonNode node, String field) {
        String value = text(node, field);
        Checks.notBlank(value, field);
        return value;
    }

    private static List<String> ips(JsonNode array) {
        List<String> ips = new ArrayList<>();
        array.forEach(ip -> ips.add(ip.asString()));
        return ips;
    }
}
