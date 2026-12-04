package io.aegisops.shield.engine.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.aegisops.shield.engine.detect.MetricSample;
import io.aegisops.shield.engine.detect.TrafficSample;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Reads TelemetryMetricEvent and TrafficSampleEvent (events/schemas) inside the common envelope.
 * Another eventType gives an empty result. A message that breaks the contract throws
 * {@link IllegalArgumentException}: the listener lets it fail, so it goes to the .dlq topic.
 */
final class TelemetryMessages {

    static final String METRIC = "TelemetryMetricEvent";
    static final String TRAFFIC = "TrafficSampleEvent";

    private TelemetryMessages() {
    }

    static Optional<MetricSample> metric(ObjectMapper json, String message) {
        JsonNode root = read(json, message);
        if (!METRIC.equals(root.path("eventType").asText())) {
            return Optional.empty();
        }
        JsonNode p = payload(root);
        return Optional.of(new MetricSample(requiredText(p, "serverId"), instant(root, "occurredAt"),
                number(p, "cpuPercent"), number(p, "memPercent"), number(p, "latencyMs"), number(p, "errorRate"),
                (long) number(p, "requestsPerSec"), requiredText(p, "status"), root.path("traceId").asText(null)));
    }

    static Optional<TrafficSample> traffic(ObjectMapper json, String message) {
        JsonNode root = read(json, message);
        if (!TRAFFIC.equals(root.path("eventType").asText())) {
            return Optional.empty();
        }
        JsonNode p = payload(root);
        JsonNode list = p.path("bySourceIp");
        if (!list.isArray()) {
            throw new IllegalArgumentException("bySourceIp must be an array");
        }
        Map<String, Long> byIp = new LinkedHashMap<>();
        for (JsonNode entry : list) {
            byIp.merge(requiredText(entry, "ip"), (long) number(entry, "requests"), Long::sum);
        }
        return Optional.of(new TrafficSample(requiredText(p, "serverId"), instant(p, "windowStart"),
                (int) number(p, "windowSeconds"), byIp, root.path("traceId").asText(null)));
    }

    private static JsonNode read(ObjectMapper json, String message) {
        if (message == null) {
            throw new IllegalArgumentException("message has no value");
        }
        try {
            return json.readTree(message);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("message is not valid JSON: " + e.getOriginalMessage());
        }
    }

    private static JsonNode payload(JsonNode root) {
        JsonNode payload = root.path("payload");
        if (!payload.isObject()) {
            throw new IllegalArgumentException("payload is missing");
        }
        return payload;
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.asText();
    }

    private static double number(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException(field + " must be a number");
        }
        return value.asDouble();
    }

    private static Instant instant(JsonNode node, String field) {
        try {
            return Instant.parse(requiredText(node, field));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(field + " is not an ISO-8601 instant: " + e.getParsedString());
        }
    }
}
