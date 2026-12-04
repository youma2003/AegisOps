package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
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

    @Autowired
    SagaRunner(RemediationSaga saga, IncidentCrudService incidents) {
        this(saga, incidents, Executors.newVirtualThreadPerTaskExecutor());
    }

    /** For tests: e.g. a "direct" executor that runs the saga in the caller's thread. */
    SagaRunner(RemediationSaga saga, IncidentCrudService incidents, ExecutorService executor) {
        this.saga = saga;
        this.incidents = incidents;
        this.executor = executor;
    }

    boolean enabled() {
        return saga.available();
    }

    void start(UUID incidentId) {
        if (!enabled()) {
            log.info("Incident {}: saga not started, shield / telemetry are not reachable from commander yet", incidentId);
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
