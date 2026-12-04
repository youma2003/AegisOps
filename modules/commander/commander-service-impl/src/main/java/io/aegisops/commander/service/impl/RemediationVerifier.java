package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Incident;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ServerStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The VERIFY step: reads the server's live metrics through telemetry and checks that the problem is gone,
 * {@code healthyInARow} samples in a row (the runbooks say 3), within at most {@code maxSamples} samples.
 *
 * <pre>
 * DDOS                 requests/s ≤ ddosMaxRps      and the server is not DOWN
 * MEMORY_LEAK          memory     &lt; maxMemPercent   and not DOWN (it may still be ISOLATED: REINTEGRATE comes after)
 * CPU_SATURATION       cpu        &lt; maxCpuPercent   and not DOWN
 * LATENCY_DEGRADATION  latency    &lt; maxLatencyMs    and not DOWN
 * SERVER_DOWN          status UP
 * </pre>
 * A sample that cannot be read (telemetry unreachable) counts as unhealthy.
 */
@Service
class RemediationVerifier {

    private static final Logger log = LoggerFactory.getLogger(RemediationVerifier.class);

    /** The thresholds; every value can be changed in application.properties (aegis.saga.verify.*). */
    record Settings(int healthyInARow, int maxSamples, long intervalMs, int ddosMaxRps,
                    double maxCpuPercent, double maxMemPercent, double maxLatencyMs) {

        static Settings defaults() {
            return new Settings(3, 6, 2000, 1000, 80, 70, 500);
        }
    }

    private final StepActions actions;
    private final Settings settings;
    private final Pause pause;

    @Autowired
    RemediationVerifier(StepActions actions,
                        @Value("${aegis.saga.verify.healthy-in-a-row:3}") int healthyInARow,
                        @Value("${aegis.saga.verify.max-samples:6}") int maxSamples,
                        @Value("${aegis.saga.verify.interval-ms:2000}") long intervalMs,
                        @Value("${aegis.saga.verify.ddos-max-rps:1000}") int ddosMaxRps,
                        @Value("${aegis.saga.verify.max-cpu-percent:80}") double maxCpuPercent,
                        @Value("${aegis.saga.verify.max-mem-percent:70}") double maxMemPercent,
                        @Value("${aegis.saga.verify.max-latency-ms:500}") double maxLatencyMs) {
        this(actions, new Settings(healthyInARow, maxSamples, intervalMs, ddosMaxRps, maxCpuPercent, maxMemPercent,
                maxLatencyMs), Pause.REAL);
    }

    RemediationVerifier(StepActions actions, Settings settings, Pause pause) {
        this.actions = actions;
        this.settings = settings;
        this.pause = pause;
    }

    /** @return true when {@code healthyInARow} samples in a row are healthy */
    boolean verify(Incident incident, String server) {
        int inARow = 0;
        for (int sample = 1; sample <= settings.maxSamples(); sample++) {
            boolean healthy = healthy(incident, server);
            inARow = healthy ? inARow + 1 : 0;
            if (inARow >= settings.healthyInARow()) {
                log.info("Incident {}: {} verified healthy ({} samples in a row)", incident.id(), server, inARow);
                return true;
            }
            if (sample < settings.maxSamples()) {
                pause.sleep(settings.intervalMs());
            }
        }
        log.warn("Incident {}: {} still unhealthy after {} samples", incident.id(), server, settings.maxSamples());
        return false;
    }

    private boolean healthy(Incident incident, String server) {
        MetricSample m;
        try {
            m = actions.telemetry().getLiveMetrics(server);
        } catch (RuntimeException unreachable) {
            log.warn("Incident {}: cannot read the metrics of {}: {}", incident.id(), server, unreachable.getMessage());
            return false;
        }
        boolean notDown = m.status() != ServerStatus.DOWN;
        return switch (incident.type()) {
            case DDOS -> notDown && m.requestsPerSec() <= settings.ddosMaxRps();
            case MEMORY_LEAK -> notDown && m.memPercent() < settings.maxMemPercent();
            case CPU_SATURATION -> notDown && m.cpuPercent() < settings.maxCpuPercent();
            case LATENCY_DEGRADATION -> notDown && m.latencyMs() < settings.maxLatencyMs();
            case SERVER_DOWN -> m.status() == ServerStatus.UP;
        };
    }
}
