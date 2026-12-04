package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.EngineStats;
import io.aegisops.shield.service.api.ShieldModule;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/engine/stats} (VIEWER and up): the Quarkus engine's live counters, asked over gRPC
 * (GetEngineStats). 503 {@code engine-unavailable} when the engine does not answer.
 */
@RestController
@RequestMapping("/api/v1/engine")
public class EngineController {

    private final ShieldModule shield;

    public EngineController(ShieldModule shield) {
        this.shield = shield;
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('VIEWER')")
    public EngineStats stats() {
        return shield.getEngineStats();
    }
}
