package io.aegisops.commander.infra;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;

import java.util.UUID;

/**
 * What the AI (or the fallback) decided for an incident (table ai_decision, one per incident).
 *
 * @param model      e.g. {@code llama3.1:8b}, or {@code rules} for the fallback
 * @param runbookId  e.g. {@code RB-01}, or {@code null} if no runbook matched
 * @param confidence 0..1
 * @param rawJson    the raw answer of the model, kept for the post-mortem
 */
public record AiDecision(
        UUID id,
        UUID incidentId,
        String model,
        String runbookId,
        String rootCause,
        double confidence,
        long latencyMs,
        boolean fallbackUsed,
        String rawJson) {

    /** Below this confidence, a CRITICAL incident waits for a human (AWAITING_APPROVAL). */
    public static final double MIN_AUTO_CONFIDENCE = 0.7;

    public AiDecision {
        Checks.notNull(id, "id");
        Checks.notNull(incidentId, "incidentId");
        Checks.notBlank(model, "model");
        Checks.notBlank(rootCause, "rootCause");
        Checks.inRange(confidence, 0, 1, "confidence");
        Checks.isTrue(latencyMs >= 0, "latencyMs must be >= 0");
    }

    /** Contract rule: CRITICAL and confidence &lt; 0.7 → a human must approve. */
    public boolean requiresApproval(Severity severity) {
        return severity == Severity.CRITICAL && confidence < MIN_AUTO_CONFIDENCE;
    }

    public DecidedBy decidedBy() {
        return fallbackUsed ? DecidedBy.FALLBACK : DecidedBy.LLM;
    }
}
