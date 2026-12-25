package io.aegisops.commander.ws.rest;

import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.service.api.CommanderModule;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/** /api/v1/runbooks : the repair procedures the AI follows. */
@RestController
@RequestMapping("/api/v1/runbooks")
@PreAuthorize("hasRole('VIEWER')")
class RunbookController {

    /** Body of POST /api/v1/runbooks (the id is chosen by commander). */
    record RunbookRequest(String code, String title, String content) {
    }

    private final CommanderModule commander;

    RunbookController(CommanderModule commander) {
        this.commander = commander;
    }

    @GetMapping
    List<Runbook> list() {
        return commander.listRunbooks();
    }

    @GetMapping("/{code}")
    Runbook get(@PathVariable("code") String code) {
        return commander.getRunbook(code);
    }

    /** 201 Created with the Location of the new runbook; 400 bad code, 409 code already used. */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<Runbook> create(@RequestBody RunbookRequest request, Authentication caller) {
        Runbook created = commander.createRunbook(request.code(), request.title(), request.content(), caller.getName());
        return ResponseEntity.created(URI.create("/api/v1/runbooks/" + created.code())).body(created);
    }
}
