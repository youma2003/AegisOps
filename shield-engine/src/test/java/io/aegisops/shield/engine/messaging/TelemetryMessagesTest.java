package io.aegisops.shield.engine.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.aegisops.shield.engine.detect.MetricSample;
import io.aegisops.shield.engine.detect.TrafficSample;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contract test: the example files of events/examples, exactly as aegis-probe sends them. */
class TelemetryMessagesTest {

    private final ObjectMapper json = new ObjectMapper();

    static String example(String name) throws IOException {
        return Files.readString(Path.of("../events/examples", name));
    }

    @Test
    void metricExample_isRead() throws IOException {
        MetricSample m = TelemetryMessages.metric(json, example("TelemetryMetricEvent.json")).orElseThrow();

        assertThat(m.serverId()).isEqualTo("web-01");
        assertThat(m.at()).isEqualTo(Instant.parse("2026-11-09T14:03:10.500Z"));
        assertThat(m.cpuPercent()).isEqualTo(37.5);
        assertThat(m.memPercent()).isEqualTo(61.2);
        assertThat(m.requestsPerSec()).isEqualTo(312);
        assertThat(m.status()).isEqualTo("UP");
        assertThat(m.traceId()).isEqualTo("a1b2c3d4e5f6");
    }

    @Test
    void trafficExample_isRead() throws IOException {
        TrafficSample t = TelemetryMessages.traffic(json, example("TrafficSampleEvent.json")).orElseThrow();

        assertThat(t.serverId()).isEqualTo("web-01");
        assertThat(t.windowStart()).isEqualTo(Instant.parse("2026-11-09T14:03:11Z"));
        assertThat(t.windowSeconds()).isEqualTo(1);
        assertThat(t.requestsByIp()).containsEntry("203.0.113.7", 812L).containsEntry("10.0.0.15", 4L);
    }

    @Test
    void otherEventTypes_areIgnored() throws IOException {
        assertThat(TelemetryMessages.metric(json, example("TrafficSampleEvent.json"))).isEmpty();
        assertThat(TelemetryMessages.traffic(json, example("ChaosInjectedEvent.json"))).isEmpty();
    }

    @Test
    void brokenMessages_areRejected() throws IOException {
        String good = example("TelemetryMetricEvent.json");
        for (String bad : new String[]{"{oops", good.replace("\"cpuPercent\": 37.5", "\"cpuPercent\": \"high\""),
                good.replace("\"serverId\": \"web-01\",", ""),
                good.replace("2026-11-09T14:03:10.500Z", "yesterday")}) {
            assertThatThrownBy(() -> TelemetryMessages.metric(json, bad)).as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
