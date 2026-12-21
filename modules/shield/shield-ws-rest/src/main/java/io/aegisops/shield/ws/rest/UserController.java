package io.aegisops.shield.ws.rest;

import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.service.api.UserView;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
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
 * User accounts, ADMIN only. No DELETE: an account is disabled ({@code PUT} with {@code "enabled": false}).
 * Answers never contain a password or its hash.
 */
@RestController
@RequestMapping("/api/v1/users")
@PreAuthorize("hasRole('ADMIN')")
public class UserController {

    private final ShieldModule shield;

    public UserController(ShieldModule shield) {
        this.shield = shield;
    }

    @GetMapping
    public List<UserView> list() {
        return shield.listUsers();
    }

    @GetMapping("/{id}")
    public UserView get(@PathVariable("id") UUID id) {
        return shield.getUser(id);
    }

    /** 201 with {@code Location: /api/v1/users/{id}}; 409 if the username is already used. */
    @PostMapping
    public ResponseEntity<UserView> create(@Valid @RequestBody CreateUserBody body, Authentication caller) {
        UserView created = shield.createUser(body.username(), body.password(), body.roles(), caller.getName());
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    /** Replaces the roles and the enabled flag; 409 if that would leave no enabled ADMIN. */
    @PutMapping("/{id}")
    public UserView update(@PathVariable("id") UUID id, @Valid @RequestBody UpdateUserBody body,
                           Authentication caller) {
        return shield.updateUser(id, body.enabled(), body.roles(), caller.getName());
    }

    @PutMapping("/{id}/password")
    public ResponseEntity<Void> resetPassword(@PathVariable("id") UUID id, @Valid @RequestBody PasswordBody body,
                                              Authentication caller) {
        shield.resetUserPassword(id, body.password(), caller.getName());
        return ResponseEntity.noContent().build();
    }
}
