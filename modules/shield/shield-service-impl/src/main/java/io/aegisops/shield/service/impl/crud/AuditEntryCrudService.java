package io.aegisops.shield.service.impl.crud;

import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.shield.dal.api.AuditEntryRepository;
import io.aegisops.shield.infra.AuditEntry;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * The only owner of {@link AuditEntryRepository}: writes and reads the audit trail.
 * The trace id is taken from the logging context (MDC), where core-ws's TraceIdFilter puts it for every request.
 */
@Service
public class AuditEntryCrudService {

    /** Most lines one call may return. */
    public static final int MAX_LIMIT = 500;

    /** Column sizes in V2 (actor, action VARCHAR(64), target VARCHAR(255)). */
    private static final int ACTOR_MAX = 64;
    private static final int TARGET_MAX = 255;

    private final AuditEntryRepository repository;
    private final Clock clock;

    public AuditEntryCrudService(AuditEntryRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * Appends one line, in the caller's transaction if there is one (so it is rolled back with the change it
     * describes), otherwise in its own.
     *
     * @param target      may be {@code null}
     * @param detailsJson a JSON object, or {@code null} (see {@link io.aegisops.shield.service.impl.AuditDetails})
     */
    public AuditEntry record(String actor, String action, String target, String detailsJson) {
        AuditEntry entry = new AuditEntry(UUID.randomUUID(), cut(actor, ACTOR_MAX), action, cut(target, TARGET_MAX),
                detailsJson, currentTraceId(), clock.instant());
        return repository.append(entry);
    }

    /** The newest lines first; {@code limit} is capped at {@link #MAX_LIMIT}. */
    public List<AuditEntry> latest(int limit) {
        return repository.findLatest(Math.min(limit, MAX_LIMIT));
    }

    /** Blank filters count as absent. */
    public PageResult<AuditEntry> search(String actor, String action, PageQuery page) {
        return repository.search(blankToNull(actor), blankToNull(action), page);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String currentTraceId() {
        String traceId = MDC.get(TraceIds.MDC_KEY);
        return TraceIds.isValid(traceId) ? traceId : null;
    }

    /** Values that come from the outside (a username typed at login) must not break the insert. */
    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
