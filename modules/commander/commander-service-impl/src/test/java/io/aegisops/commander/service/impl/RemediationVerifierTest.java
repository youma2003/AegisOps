package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Incident;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ServerStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RemediationVerifierTest {

    private static final Instant NOW = Instant.parse("2026-11-09T14:03:12Z");

    private final FakeServices.Calls calls = new FakeServices.Calls();
    private final FakeServices.FakeTelemetry telemetry = new FakeServices.FakeTelemetry(calls);
    private final RemediationVerifier verifier = new RemediationVerifier(
            new StepActions(new FakeServices.FakeShield(calls), telemetry),
            new RemediationVerifier.Settings(3, 6, 0, 1000, 80, 70, 500), Pause.NONE);

    @Test
    void ddos_threeHealthySamplesInARow_passes() {
        telemetry.metrics = server -> sample(200, 30, 40, ServerStatus.UP);

        assertThat(verifier.verify(incident(AnomalyType.DDOS), "web-01")).isTrue();
        assertThat(calls.log).hasSize(3);
    }

    @Test
    void anUnhealthySample_restartsTheCount() {
        // bad, good, bad, good, good, good: passes on the 6th sample
        queue(sample(5000, 30, 40, ServerStatus.UP), sample(200, 30, 40, ServerStatus.UP),
                sample(5000, 30, 40, ServerStatus.UP), sample(200, 30, 40, ServerStatus.UP),
                sample(200, 30, 40, ServerStatus.UP), sample(200, 30, 40, ServerStatus.UP));

        assertThat(verifier.verify(incident(AnomalyType.DDOS), "web-01")).isTrue();
        assertThat(calls.log).hasSize(6);
    }

    @Test
    void stillUnhealthyAfterTheLastSample_fails() {
        telemetry.metrics = server -> sample(5000, 30, 40, ServerStatus.UP);

        assertThat(verifier.verify(incident(AnomalyType.DDOS), "web-01")).isFalse();
        assertThat(calls.log).hasSize(6);
    }

    @Test
    void metricsThatCannotBeRead_countAsUnhealthy() {
        telemetry.metrics = server -> { throw new IllegalStateException("telemetry down"); };

        assertThat(verifier.verify(incident(AnomalyType.DDOS), "web-01")).isFalse();
    }

    @Test
    void memoryLeak_checksMemory_andAcceptsAnIsolatedServer() {
        telemetry.metrics = server -> sample(0, 30, 45, ServerStatus.ISOLATED);
        assertThat(verifier.verify(incident(AnomalyType.MEMORY_LEAK), "db-01")).isTrue();

        telemetry.metrics = server -> sample(0, 30, 92, ServerStatus.ISOLATED);
        assertThat(verifier.verify(incident(AnomalyType.MEMORY_LEAK), "db-01")).isFalse();
    }

    @Test
    void serverDown_needsTheServerUp() {
        telemetry.metrics = server -> sample(0, 10, 10, ServerStatus.DEGRADED);
        assertThat(verifier.verify(incident(AnomalyType.SERVER_DOWN), "cache-01")).isFalse();

        telemetry.metrics = server -> sample(0, 10, 10, ServerStatus.UP);
        assertThat(verifier.verify(incident(AnomalyType.SERVER_DOWN), "cache-01")).isTrue();
    }

    private void queue(MetricSample... samples) {
        Deque<MetricSample> queue = new ArrayDeque<>(List.of(samples));
        telemetry.metrics = server -> queue.poll();
    }

    private static MetricSample sample(int rps, double cpu, double mem, ServerStatus status) {
        return new MetricSample("web-01", NOW, cpu, mem, 50, 0.0, rps, status);
    }

    private static Incident incident(AnomalyType type) {
        return Incident.open("an-" + type, "web-01", type, Severity.CRITICAL, NOW);
    }
}
