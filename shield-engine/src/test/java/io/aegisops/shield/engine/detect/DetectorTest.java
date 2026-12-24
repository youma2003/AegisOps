package io.aegisops.shield.engine.detect;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DetectorTest {

    private static final Instant T0 = Instant.parse("2026-11-09T14:03:00Z");
    private static final Rule DDOS = Rule.of("r-rps-ip", "rps_per_ip", "GT", 500, 5, "CRITICAL", "DDOS");
    private static final Rule CPU = Rule.of("r-cpu", "cpu_percent", "GT", 90, 10, "HIGH", "CPU_SATURATION");
    private static final Rule LEAK = Rule.of("r-leak", "mem_slope", "GT", 5, 30, "HIGH", "MEMORY_LEAK");

    private final Detector detector = new Detector(Duration.ofSeconds(60), 20);

    @Test
    void ddos_alertsOnce_withTheBiggestSendersFirst_andTheTraceOfTheSample() {
        detector.replaceRules(1, List.of(DDOS));
        List<Detection> found = new ArrayList<>();
        for (int s = 0; s < 6; s++) {
            found.addAll(detector.onTraffic(traffic(s, Map.of("203.0.113.7", 812L, "203.0.113.8", 650L,
                    "10.0.0.15", 4L))));
        }

        assertThat(found).singleElement().satisfies(d -> {
            assertThat(d.anomalyType()).isEqualTo("DDOS");
            assertThat(d.severity()).isEqualTo("CRITICAL");
            assertThat(d.ruleId()).isEqualTo("r-rps-ip");
            assertThat(d.metric()).isEqualTo("rps_per_ip");
            assertThat(d.observedValue()).isEqualTo(812);
            assertThat(d.threshold()).isEqualTo(500);
            assertThat(d.windowSeconds()).isEqualTo(5);
            assertThat(d.suspectIps()).containsExactly("203.0.113.7", "203.0.113.8");
            assertThat(d.traceId()).isEqualTo("trace-traffic");
            assertThat(d.anomalyId()).startsWith("an-");
        });
    }

    @Test
    void oneSpikeAtStartup_isNotAnAnomaly() {
        detector.replaceRules(1, List.of(DDOS));
        assertThat(detector.onTraffic(traffic(0, Map.of("203.0.113.7", 5000L)))).isEmpty();
        assertThat(detector.onTraffic(traffic(1, Map.of("203.0.113.7", 5000L)))).isEmpty();
        assertThat(detector.onTraffic(traffic(3, Map.of("203.0.113.7", 5000L)))).hasSize(1);
    }

    @Test
    void blockedAttackers_areNotSuspects_soTheAlertStops() {
        detector.replaceRules(1, List.of(DDOS));
        detector.replaceBlocklist(1, Set.of("203.0.113.7"));
        List<Detection> found = new ArrayList<>();
        for (int s = 0; s < 6; s++) {
            found.addAll(detector.onTraffic(traffic(s, Map.of("203.0.113.7", 900L, "203.0.113.9", 700L))));
        }
        assertThat(found).singleElement().satisfies(d -> assertThat(d.suspectIps()).containsExactly("203.0.113.9"));

        detector.replaceBlocklist(2, Set.of("203.0.113.7", "203.0.113.9"));
        for (int s = 6; s < 12; s++) {
            assertThat(detector.onTraffic(traffic(s, Map.of("203.0.113.7", 900L, "203.0.113.9", 700L)))).isEmpty();
        }
    }

    @Test
    void attackersStartingTogether_areAllInTheFirstAlert_evenIfOnlyOneCrossedTheAverageYet() {
        detector.replaceRules(1, List.of(DDOS));
        for (int s = 0; s < 10; s++) {
            assertThat(detector.onTraffic(traffic(s, Map.of("10.0.0.15", 50L)))).isEmpty();
        }
        List<Detection> found = new ArrayList<>();
        for (int s = 10; s < 13; s++) { // after 3 s: 520 on average for one, 480 for the other
            found.addAll(detector.onTraffic(traffic(s, Map.of("203.0.113.7", 867L, "203.0.113.8", 800L,
                    "10.0.0.15", 50L))));
        }
        assertThat(found).singleElement().satisfies(d -> {
            assertThat(d.suspectIps()).containsExactly("203.0.113.7", "203.0.113.8");
            assertThat(d.observedValue()).isGreaterThan(500);
        });
    }

    @Test
    void anAttackerJoiningLater_isReportedToo_onceTheCooldownIsOver() {
        detector.replaceRules(1, List.of(DDOS));
        for (int s = 0; s < 20; s++) { // the second attacker joins at 8 s: the alert is already out
            detector.onTraffic(traffic(s, s < 8 ? Map.of("203.0.113.7", 900L)
                    : Map.of("203.0.113.7", 900L, "203.0.113.8", 900L)));
        }
        detector.replaceBlocklist(1, Set.of("203.0.113.7")); // the AI blocked the only IP it was told about
        List<Detection> found = new ArrayList<>();
        for (int s = 20; s < 120; s++) {
            found.addAll(detector.onTraffic(traffic(s, Map.of("203.0.113.7", 900L, "203.0.113.8", 900L))));
        }
        assertThat(found).singleElement().satisfies(d -> {
            assertThat(d.suspectIps()).containsExactly("203.0.113.8");
            assertThat(d.detectedAt()).isAfter(T0.plusSeconds(60));
        });
    }

    @Test
    void sameEpisode_alertsOnce_aNewEpisodeAfterTheCooldown_alertsAgain() {
        detector.replaceRules(1, List.of(DDOS));
        Map<String, Long> attack = Map.of("203.0.113.7", 900L);
        int alerts = 0;
        for (int s = 0; s < 20; s++) {
            alerts += detector.onTraffic(traffic(s, attack)).size();
        }
        assertThat(alerts).as("one episode, one alert").isEqualTo(1);

        for (int s = 20; s < 30; s++) {
            detector.onTraffic(traffic(s, Map.of("10.0.0.15", 3L))); // calm: the episode ends
        }
        int beforeCooldown = 0;
        for (int s = 30; s < 40; s++) {
            beforeCooldown += detector.onTraffic(traffic(s, attack)).size();
        }
        assertThat(beforeCooldown).as("new episode, but within 60 s of the last alert").isZero();

        int afterCooldown = 0;
        for (int s = 40; s < 80; s++) {
            afterCooldown += detector.onTraffic(traffic(s, s < 50 ? Map.of("10.0.0.15", 3L) : attack)).size();
        }
        assertThat(afterCooldown).isEqualTo(1);
    }

    @Test
    void cpuRule_usesTheAverageOfTheWindow() {
        detector.replaceRules(1, List.of(CPU));
        List<Detection> found = new ArrayList<>();
        // 10 s at 50 %, then the CPU climbs to 99 %: the 10 s average crosses 90 only after a while
        for (int i = 0; i < 20; i++) {
            found.addAll(detector.onMetric(metric(i * 500L, 50, 40, "UP")));
        }
        assertThat(found).isEmpty();
        for (int i = 20; i < 30; i++) {
            assertThat(detector.onMetric(metric(i * 500L, 99, 40, "UP"))).as("average still under 90").isEmpty();
        }
        for (int i = 30; i < 60; i++) {
            found.addAll(detector.onMetric(metric(i * 500L, 99, 40, "UP")));
        }
        assertThat(found).singleElement().satisfies(d -> {
            assertThat(d.anomalyType()).isEqualTo("CPU_SATURATION");
            assertThat(d.observedValue()).isGreaterThan(90);
            assertThat(d.suspectIps()).isEmpty();
        });
    }

    @Test
    void memoryLeak_isTheSlopeOfMemory() {
        detector.replaceRules(1, List.of(LEAK));
        List<Detection> found = new ArrayList<>();
        // +0.1 point every 500 ms = 12 points per minute
        for (int i = 0; i < 80; i++) {
            found.addAll(detector.onMetric(metric(i * 500L, 30, 40 + i * 0.1, "UP")));
        }
        assertThat(found).singleElement().satisfies(d -> {
            assertThat(d.anomalyType()).isEqualTo("MEMORY_LEAK");
            assertThat(d.metric()).isEqualTo("mem_slope");
            assertThat(d.observedValue()).isCloseTo(12.0, org.assertj.core.data.Offset.offset(0.01));
        });

        Detector flat = new Detector(Duration.ofSeconds(60), 20);
        flat.replaceRules(1, List.of(LEAK));
        for (int i = 0; i < 80; i++) {
            assertThat(flat.onMetric(metric(i * 500L, 30, 70 + (i % 2) * 0.5, "UP"))).isEmpty();
        }
    }

    @Test
    void serverDown_alertsWithoutAnyRule_onceUntilItIsBack() {
        assertThat(detector.onMetric(metric(0, 10, 10, "UP"))).isEmpty();
        assertThat(detector.onMetric(metric(500, 0, 0, "DOWN"))).singleElement().satisfies(d -> {
            assertThat(d.anomalyType()).isEqualTo("SERVER_DOWN");
            assertThat(d.severity()).isEqualTo("CRITICAL");
            assertThat(d.ruleId()).isEqualTo(Detector.SERVER_DOWN_RULE);
            assertThat(d.windowSeconds()).isNull();
        });
        assertThat(detector.onMetric(metric(1000, 0, 0, "DOWN"))).isEmpty();
    }

    @Test
    void syncs_olderVersionsAreIgnored() {
        assertThat(detector.replaceRules(10, List.of(DDOS))).isEqualTo(Detector.SyncResult.APPLIED);
        assertThat(detector.replaceRules(9, List.of())).isEqualTo(Detector.SyncResult.STALE);
        assertThat(detector.ruleCount()).isEqualTo(1);
        assertThat(detector.rulesVersion()).isEqualTo(10);
        assertThat(detector.replaceBlocklist(5, Set.of("203.0.113.7"))).isEqualTo(Detector.SyncResult.APPLIED);
        assertThat(detector.replaceBlocklist(4, Set.of())).isEqualTo(Detector.SyncResult.STALE);
    }

    @Test
    void invalidRules_areRefused() {
        assertThatThrownBy(() -> Rule.of("r", "bogus", "GT", 1, 5, "HIGH", "DDOS")).hasMessageContaining("metric");
        assertThatThrownBy(() -> Rule.of("r", "cpu_percent", "EQ", 1, 5, "HIGH", "DDOS")).hasMessageContaining("GT or LT");
        assertThatThrownBy(() -> Rule.of("r", "cpu_percent", "GT", 1, 0, "HIGH", "DDOS")).hasMessageContaining("windowS");
        assertThatThrownBy(() -> Rule.of("r", "cpu_percent", "GT", 1, 5, "SEVERITY_UNSPECIFIED", "DDOS"))
                .hasMessageContaining("severity");
        assertThatThrownBy(() -> Rule.of(" ", "cpu_percent", "GT", 1, 5, "HIGH", "DDOS")).hasMessageContaining("ruleId");
    }

    private static TrafficSample traffic(int second, Map<String, Long> byIp) {
        return new TrafficSample("web-01", T0.plusSeconds(second), 1, byIp, "trace-traffic");
    }

    private static MetricSample metric(long millis, double cpu, double mem, String status) {
        return new MetricSample("web-01", T0.plusMillis(millis), cpu, mem, 80, 0.01, 300, status, "trace-metric");
    }
}
