package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.Checks;
import io.aegisops.shield.infra.ProcessedRequest;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import io.aegisops.shield.service.impl.crud.ProcessedRequestCrudService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Writes the chaos experiments into the audit trail, so a reader can tell a drill from a real attack.
 * Only the trail: detection never uses it, the engine must find the attack from the telemetry alone.
 */
@Service
public class ChaosAuditService {

    private static final String KEY_PREFIX = "event:";

    private final ProcessedRequestCrudService processed;
    private final AuditEntryCrudService audit;
    private final Clock clock;

    public ChaosAuditService(ProcessedRequestCrudService processed, AuditEntryCrudService audit, Clock clock) {
        this.processed = processed;
        this.audit = audit;
        this.clock = clock;
    }

    /** @return {@code false} if this event was already recorded (Kafka may deliver it twice): nothing is written then */
    @Transactional
    public boolean record(ChaosEvent event) {
        Checks.notNull(event, "event");
        String key = KEY_PREFIX + event.eventId();
        if (processed.findByKey(key).isPresent()) {
            return false;
        }
        String action = switch (event.phase()) {
            case INJECTED -> AuditActions.CHAOS_INJECTED;
            case STOPPED -> AuditActions.CHAOS_STOPPED;
        };
        audit.record(AuditActions.SYSTEM, action, event.serverId(),
                AuditDetails.with("chaosId", event.chaosId())
                        .and("scenarioId", event.scenarioId())
                        .and("type", event.type())
                        .and("intensity", event.intensity())
                        .and("attackerIps", String.join(",", event.attackerIps()))
                        .and("startedBy", event.startedBy())
                        .json());
        // Same transaction: two copies racing cannot both commit (unique key).
        processed.save(ProcessedRequest.of(key, action, null, clock.instant()));
        return true;
    }
}
