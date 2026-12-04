package io.aegisops.shield.engine;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.smallrye.reactive.messaging.memory.InMemoryConnector;

import java.util.HashMap;
import java.util.Map;

/** Replaces the Kafka channels with in-memory ones for @QuarkusTest: no broker, no Docker. */
public class InMemoryKafka implements QuarkusTestResourceLifecycleManager {

    @Override
    public Map<String, String> start() {
        Map<String, String> config = new HashMap<>();
        config.putAll(InMemoryConnector.switchIncomingChannelsToInMemory("telemetry-metrics", "telemetry-traffic"));
        config.putAll(InMemoryConnector.switchOutgoingChannelsToInMemory("alerts-critical"));
        return config;
    }

    @Override
    public void stop() {
        InMemoryConnector.clear();
    }
}
