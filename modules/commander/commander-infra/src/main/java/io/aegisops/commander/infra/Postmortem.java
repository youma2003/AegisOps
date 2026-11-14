package io.aegisops.commander.infra;

import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.UUID;

/** Markdown post-mortem written by the AI once an incident is closed (table postmortem, one per incident). */
public record Postmortem(UUID id, UUID incidentId, String markdown, Instant generatedAt) {

    public Postmortem {
        Checks.notNull(id, "id");
        Checks.notNull(incidentId, "incidentId");
        Checks.notBlank(markdown, "markdown");
        Checks.notNull(generatedAt, "generatedAt");
    }
}
