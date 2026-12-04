package io.aegisops.shield.ws.rest;

import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.service.api.ShieldModule;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Anomalies detected by the engine, read by VIEWER and up. */
@RestController
@RequestMapping("/api/v1/anomalies")
public class AnomalyController {

    private final ShieldModule shield;

    public AnomalyController(ShieldModule shield) {
        this.shield = shield;
    }

    /**
     * History, open and closed, newest first:
     * {@code GET /api/v1/anomalies?serverId=web-01&from=2026-12-01T00:00:00Z&page=0&size=50}.
     * Every parameter is optional.
     */
    @GetMapping
    @PreAuthorize("hasRole('VIEWER')")
    public PageResult<AnomalyRecord> history(
            @RequestParam(name = "serverId", required = false) @Size(max = 64) String serverId,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(PageQuery.MAX_SIZE) int size) {
        return shield.listAnomalies(serverId, from, new PageQuery(page, size));
    }

    /** The anomalies still open on one server: {@code GET /api/v1/anomalies/active?serverId=web-01}. */
    @GetMapping("/active")
    @PreAuthorize("hasRole('VIEWER')")
    public List<AnomalyRecord> active(@RequestParam("serverId") @NotBlank @Size(max = 64) String serverId) {
        return shield.listActiveAnomalies(serverId);
    }
}
