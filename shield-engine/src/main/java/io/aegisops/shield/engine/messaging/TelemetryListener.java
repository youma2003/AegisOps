package io.aegisops.shield.engine.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.aegisops.shield.engine.EngineCounters;
import io.aegisops.shield.engine.detect.Detector;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Incoming;

/**
 * The engine's Kafka entry: every telemetry event goes through the detector; what it finds is published.
 * A message that breaks the contract throws, so the connector sends it to {@code <topic>.dlq}
 * (failure-strategy in application.properties) and the stream goes on.
 */
@ApplicationScoped
public class TelemetryListener {

    @Inject
    ObjectMapper json;

    @Inject
    Detector detector;

    @Inject
    AlertPublisher alerts;

    @Inject
    EngineCounters counters;

    @Incoming("telemetry-metrics")
    public void onMetric(String message) {
        counters.eventReceived();
        TelemetryMessages.metric(json, message).ifPresent(sample -> detector.onMetric(sample).forEach(alerts::publish));
    }

    @Incoming("telemetry-traffic")
    public void onTraffic(String message) {
        counters.eventReceived();
        TelemetryMessages.traffic(json, message).ifPresent(sample -> detector.onTraffic(sample).forEach(alerts::publish));
    }
}
