package io.aegisops.shield.ws.rest;

import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.shield.service.api.ShieldModule;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The regulatory audit trail, ADMIN only, newest first:
 * {@code GET /api/v1/audit?actor=alice&action=BLOCK_IP&page=0&size=50} (every parameter optional, exact match).
 * Read only: there is no endpoint (and no database permission) to change or delete a line.
 */
@RestController
@RequestMapping("/api/v1/audit")
public class AuditController {

    private final ShieldModule shield;

    public AuditController(ShieldModule shield) {
        this.shield = shield;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public PageResult<AuditEntryView> search(
            @RequestParam(name = "actor", required = false) @Size(max = 64) String actor,
            @RequestParam(name = "action", required = false) @Size(max = 64) String action,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(PageQuery.MAX_SIZE) int size) {
        return shield.searchAuditEntries(actor, action, new PageQuery(page, size)).map(AuditEntryView::of);
    }
}
