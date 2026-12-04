package io.aegisops.shield.ws.rest;

import com.fasterxml.jackson.annotation.JsonRawValue;
import io.aegisops.shield.infra.AuditEntry;

import java.time.Instant;
import java.util.UUID;

/**
 * One audit line as JSON. {@code details} is the stored JSON object itself, not a string holding JSON.
 */
public record AuditEntryView(UUID id, String actor, String action, String target,
                             @JsonRawValue String details, String traceId, Instant at) {

    static AuditEntryView of(AuditEntry e) {
        return new AuditEntryView(e.id(), e.actor(), e.action(), e.target(), e.detailsJson(), e.traceId(), e.at());
    }
}
