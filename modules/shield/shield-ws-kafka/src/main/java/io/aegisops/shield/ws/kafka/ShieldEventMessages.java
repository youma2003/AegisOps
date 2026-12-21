package io.aegisops.shield.ws.kafka;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.core.infra.event.EventTypes;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the events shield listens to, inside the envelope of events/schemas/envelope.schema.json.
 * Unknown fields are ignored (adding a field is allowed by the contract). A message of another event type gives
 * an empty result (nothing for shield). A message that breaks the contract throws {@link ValidationException}:
 * it can never succeed, so the error handler sends it to the {@code .dlq} topic at once.
 */
final class ShieldEventMessages {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** What a listener needs: the payload, plus the envelope's trace id and time. */
    record Received<T>(String traceId, Instant occurredAt, T payload) {
    }

    /** The part of AutoRemediationCompletedEvent shield uses. */
    record RemediationOutcome(String anomalyId, String incidentId, String status) {

        boolean resolved() {
            return "RESOLVED".equals(status);
        }
    }

    private ShieldEventMessages() {
    }

    /** aegis.alerts.critical (events/schemas/critical-anomaly.schema.json) */
    static Optional<Received<CriticalAnomalyPayload>> criticalAnomaly(String json) {
        JsonNode root = read(json);
        if (!EventTypes.CRITICAL_ANOMALY_DETECTED.equals(text(root, "eventType"))) {
            return Optional.empty();
        }
        JsonNode p = payload(root);
        try {
            JsonNode window = p.get("windowSeconds");
            CriticalAnomalyPayload payload = new CriticalAnomalyPayload(
                    text(p, "anomalyId"),
                    text(p, "serverId"),
                    AnomalyType.valueOf(required(p, "anomalyType")),
                    Severity.valueOf(required(p, "severity")),
                    Instant.parse(required(p, "detectedAt")),
                    text(p, "ruleId"),
                    text(p, "metric"),
                    number(p, "observedValue"),
                    number(p, "threshold"),
                    window == null || window.isNull() ? null : window.asInt(),
                    strings(p.path("suspectIps")));
            return Optional.of(envelope(root, payload));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new ValidationException("Invalid CriticalAnomalyDetectedEvent: " + e.getMessage());
        }
    }

    /** aegis.remediation.completed (events/schemas/remediation-completed.schema.json) */
    static Optional<Received<RemediationOutcome>> remediationCompleted(String json) {
        JsonNode root = read(json);
        if (!EventTypes.AUTO_REMEDIATION_COMPLETED.equals(text(root, "eventType"))) {
            return Optional.empty();
        }
        JsonNode p = payload(root);
        return Optional.of(envelope(root, new RemediationOutcome(
                required(p, "anomalyId"), text(p, "incidentId"), required(p, "status"))));
    }

    /** aegis.chaos.lifecycle (events/schemas/chaos-lifecycle.schema.json) */
    static Optional<Received<ChaosEvent>> chaos(String json) {
        JsonNode root = read(json);
        String eventType = text(root, "eventType");
        ChaosEvent.Phase phase;
        if (EventTypes.CHAOS_INJECTED.equals(eventType)) {
            phase = ChaosEvent.Phase.INJECTED;
        } else if (EventTypes.CHAOS_STOPPED.equals(eventType)) {
            phase = ChaosEvent.Phase.STOPPED;
        } else {
            return Optional.empty();
        }
        JsonNode p = payload(root);
        Double intensity = text(p, "intensity") == null ? null : Double.valueOf(number(p, "intensity"));
        return Optional.of(envelope(root, new ChaosEvent(text(root, "eventId"), phase,
                text(p, "chaosId"), text(p, "scenarioId"), text(p, "serverId"), text(p, "type"),
                intensity, strings(p.path("attackerIps")), text(p, "startedBy"))));
    }

    private static <T> Received<T> envelope(JsonNode root, T payload) {
        try {
            return new Received<>(text(root, "traceId"), Instant.parse(required(root, "occurredAt")), payload);
        } catch (DateTimeParseException e) {
            throw new ValidationException("Invalid envelope occurredAt: " + e.getParsedString());
        }
    }

    private static JsonNode read(String json) {
        if (json == null) {
            throw new ValidationException("Message has no value");
        }
        try {
            return JSON.readTree(json);
        } catch (JacksonException e) {
            throw new ValidationException("Message is not valid JSON: " + e.getOriginalMessage());
        }
    }

    private static JsonNode payload(JsonNode root) {
        JsonNode payload = root.path("payload");
        Checks.isTrue(payload.isObject(), "payload is missing");
        return payload;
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

    private static double number(JsonNode node, String field) {
        JsonNode value = node.get(field);
        Checks.isTrue(value != null && value.isNumber(), field + " must be a number");
        return value.asDouble();
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asString()));
        return values;
    }
}
