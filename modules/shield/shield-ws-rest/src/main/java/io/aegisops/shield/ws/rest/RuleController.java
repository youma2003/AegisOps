package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.ShieldModule;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/**
 * Detection rules: everyone reads (VIEWER and up), ADMIN changes. Every change is audited with the caller's
 * username and pushed to shield-engine by the service layer.
 */
@RestController
@RequestMapping("/api/v1/rules")
public class RuleController {

    private final ShieldModule shield;

    public RuleController(ShieldModule shield) {
        this.shield = shield;
    }

    @GetMapping
    @PreAuthorize("hasRole('VIEWER')")
    public List<ThresholdRule> list() {
        return shield.listRules();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('VIEWER')")
    public ThresholdRule get(@PathVariable("id") UUID id) {
        return shield.getRule(id);
    }

    /** 201 with {@code Location: /api/v1/rules/{id}}. */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ThresholdRule> create(@Valid @RequestBody RuleBody body, Authentication caller) {
        ThresholdRule created = shield.createRule(body.toRequest(), caller.getName());
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ThresholdRule update(@PathVariable("id") UUID id, @Valid @RequestBody RuleBody body, Authentication caller) {
        return shield.updateRule(id, body.toRequest(), caller.getName());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable("id") UUID id, Authentication caller) {
        shield.deleteRule(id, caller.getName());
        return ResponseEntity.noContent().build();
    }
}
