package io.aegisops.shield.ws.kafka;

import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.service.api.ShieldModule;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShieldEventListenersTest {

    private final ShieldModule shield = mock(ShieldModule.class);
    private final ShieldEventListeners listeners = new ShieldEventListeners(shield);

    @Test
    void criticalAnomaly_isRecorded_underTheEnvelopesTraceId() throws IOException {
        AtomicReference<String> trace = new AtomicReference<>();
        when(shield.recordAnomaly(any())).thenAnswer(call -> {
            trace.set(MDC.get(TraceIds.MDC_KEY));
            return new AnomalyRecord(UUID.randomUUID(), "an-5521", "web-01", io.aegisops.core.infra.AnomalyType.DDOS,
                    io.aegisops.core.infra.Severity.CRITICAL, 812, 500, List.of(), Instant.now(), null);
        });

        listeners.onCriticalAnomaly(ShieldEventMessagesTest.example("CriticalAnomalyDetectedEvent.json"));

        assertThat(trace.get()).isEqualTo("a1b2c3d4e5f6");
        assertThat(MDC.get(TraceIds.MDC_KEY)).as("cleaned after the call").isNull();
    }

    @Test
    void resolvedRemediation_closesTheAnomalyAtTheEventTime() throws IOException {
        when(shield.resolveAnomaly(any(), any())).thenReturn(Optional.empty());

        listeners.onRemediationCompleted(ShieldEventMessagesTest.example("AutoRemediationCompletedEvent.json"));

        verify(shield).resolveAnomaly("an-5521", Instant.parse("2026-11-09T14:03:16Z"));
    }

    @Test
    void failedOrEscalatedRemediation_leavesTheAnomalyOpen() throws IOException {
        String example = ShieldEventMessagesTest.example("AutoRemediationCompletedEvent.json");
        for (String status : new String[]{"FAILED", "COMPENSATED", "ESCALATED"}) {
            listeners.onRemediationCompleted(example.replace("\"RESOLVED\"", "\"" + status + "\""));
        }
        verify(shield, never()).resolveAnomaly(any(), any());
    }
}
