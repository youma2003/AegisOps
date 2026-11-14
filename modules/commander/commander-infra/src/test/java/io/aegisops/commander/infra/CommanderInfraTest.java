package io.aegisops.commander.infra;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ValidationException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static io.aegisops.commander.infra.IncidentStatus.AWAITING_APPROVAL;
import static io.aegisops.commander.infra.IncidentStatus.DIAGNOSING;
import static io.aegisops.commander.infra.IncidentStatus.PLANNED;
import static io.aegisops.commander.infra.IncidentStatus.REMEDIATING;
import static io.aegisops.commander.infra.IncidentStatus.RESOLVED;
import static io.aegisops.commander.infra.IncidentStatus.VERIFYING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommanderInfraTest {

    private static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z");

    @Test
    void happyPath() {
        Incident i = Incident.open("an-5521", "web-01", AnomalyType.DDOS, Severity.CRITICAL, T0);
        for (IncidentStatus s : new IncidentStatus[]{DIAGNOSING, PLANNED, REMEDIATING, VERIFYING}) {
            i = i.moveTo(s, T0);
            assertNull(i.resolvedAt());
        }
        Incident resolved = i.moveTo(RESOLVED, T0.plusSeconds(4));
        assertTrue(resolved.isClosed());
        assertEquals(T0.plusSeconds(4), resolved.resolvedAt());
        assertEquals(Optional.of(RemediationOutcome.RESOLVED), RESOLVED.outcome());
    }

    @Test
    void forbiddenTransitionIs409() {
        Incident i = Incident.open("an-5521", "web-01", AnomalyType.DDOS, Severity.CRITICAL, T0);
        ConflictException e = assertThrows(ConflictException.class, () -> i.moveTo(RESOLVED, T0));
        assertEquals(409, e.type().httpStatus());
        assertEquals("incident-invalid-transition", e.type().slug());
    }

    @Test
    void approvalOnlyFromPlanned() {
        assertTrue(PLANNED.canMoveTo(AWAITING_APPROVAL));
        assertTrue(AWAITING_APPROVAL.canMoveTo(REMEDIATING));
        assertFalse(REMEDIATING.canMoveTo(AWAITING_APPROVAL));
        assertTrue(IncidentStatus.FAILED.canMoveTo(IncidentStatus.ESCALATED));
        assertFalse(IncidentStatus.FAILED.isTerminal());
    }

    @Test
    void compensations() {
        assertEquals(Optional.of(ActionType.UNBLOCK_IP), ActionType.BLOCK_IP.compensation());
        assertEquals(Optional.of(ActionType.REINTEGRATE), ActionType.ISOLATE.compensation());
        assertEquals(Optional.empty(), ActionType.RESTART.compensation());
    }

    @Test
    void plannedStep() {
        UUID incident = UUID.randomUUID();
        RemediationStep step = RemediationStep.planned(incident, 1, ActionType.BLOCK_IP, "203.0.113.7");
        assertEquals(ActionType.UNBLOCK_IP, step.compensationAction());
        assertEquals(incident + "-1", step.idempotencyKey());
        assertFalse(step.needsCompensation());
        assertTrue(step.withStatus(StepStatus.DONE).needsCompensation());
        assertEquals(1, step.withAttempt().attempts());

        assertThrows(ValidationException.class, () -> new RemediationStep(UUID.randomUUID(), incident, 1,
                ActionType.BLOCK_IP, "203.0.113.7", StepStatus.PENDING, ActionType.REINTEGRATE, 0, "k"));
    }

    @Test
    void approvalRule() {
        AiDecision unsure = new AiDecision(UUID.randomUUID(), UUID.randomUUID(), "llama3.1:8b", "RB-01",
                "Volumetric DDoS from 3 IPs", 0.6, 1200, false, "{}");
        assertTrue(unsure.requiresApproval(Severity.CRITICAL));
        assertFalse(unsure.requiresApproval(Severity.HIGH));
        assertEquals(DecidedBy.LLM, unsure.decidedBy());

        AiDecision sure = new AiDecision(UUID.randomUUID(), UUID.randomUUID(), "rules", "RB-01",
                "Volumetric DDoS", 0.9, 3, true, null);
        assertFalse(sure.requiresApproval(Severity.CRITICAL));
        assertEquals(DecidedBy.FALLBACK, sure.decidedBy());
    }

    @Test
    void runbookCode() {
        new Runbook(UUID.randomUUID(), "RB-01", "DDoS mitigation", "1. BLOCK_IP each suspect");
        assertThrows(ValidationException.class,
                () -> new Runbook(UUID.randomUUID(), "ddos", "DDoS mitigation", "..."));
    }
}
