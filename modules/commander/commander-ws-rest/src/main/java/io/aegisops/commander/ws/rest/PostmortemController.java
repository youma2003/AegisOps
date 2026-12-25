package io.aegisops.commander.ws.rest;

import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.service.api.CommanderModule;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** /api/v1/postmortems/{incidentId} : the Markdown report written once the incident is closed. */
@RestController
@RequestMapping("/api/v1/postmortems")
@PreAuthorize("hasRole('VIEWER')")
class PostmortemController {

    private final CommanderModule commander;

    PostmortemController(CommanderModule commander) {
        this.commander = commander;
    }

    @GetMapping("/{incidentId}")
    Postmortem get(@PathVariable("incidentId") UUID incidentId) {
        return commander.getPostmortem(incidentId);
    }
}
