package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Starts sagas in the background, so "approve" answers at once and the dashboard shows the steps progressing.
 * At startup it resumes the sagas a restart interrupted (incidents still REMEDIATING or VERIFYING).
 * Does nothing while the saga is unavailable (shield / telemetry not wired in this app).
 */
@Service
class SagaRunner implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(SagaRunner.class);

    private final RemediationSaga saga;
    private final IncidentCrudService incidents;
    private final ExecutorService executor;
    private final boolean switchedOn;

    /** {@code aegis.saga.enabled=false} switches the saga off (e.g. an app test without shield / telemetry running). */
    @Autowired
    SagaRunner(RemediationSaga saga, IncidentCrudService incidents,
               @Value("${aegis.saga.enabled:true}") boolean switchedOn) {
        this(saga, incidents, Executors.newVirtualThreadPerTaskExecutor(), switchedOn);
    }

    /** For tests: e.g. a "direct" executor that runs the saga in the caller's thread. */
    SagaRunner(RemediationSaga saga, IncidentCrudService incidents, ExecutorService executor) {
        this(saga, incidents, executor, true);
    }

    private SagaRunner(RemediationSaga saga, IncidentCrudService incidents, ExecutorService executor, boolean switchedOn) {
        this.saga = saga;
        this.incidents = incidents;
        this.executor = executor;
        this.switchedOn = switchedOn;
    }

    /** On when it is not switched off and both shield and telemetry are reachable from this app. */
    boolean enabled() {
        return switchedOn && saga.available();
    }

    void start(UUID incidentId) {
        if (!enabled()) {
            log.info("Incident {}: saga not started (switched off, or shield / telemetry not reachable)", incidentId);
            return;
        }
        executor.execute(() -> {
            try {
                saga.run(incidentId);
            } catch (RuntimeException e) {
                log.error("Saga of incident {} stopped: {}", incidentId, e.getMessage(), e);
            }
        });
    }

    @EventListener(ContextRefreshedEvent.class)
    void resumeInterruptedSagas() {
        if (!enabled()) {
            return;
        }
        List<Incident> interrupted = new ArrayList<>(incidents.findByStatus(IncidentStatus.REMEDIATING));
        interrupted.addAll(incidents.findByStatus(IncidentStatus.VERIFYING));
        interrupted.forEach(incident -> {
            log.info("Resuming the saga of incident {} ({})", incident.id(), incident.status());
            start(incident.id());
        });
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }
}
