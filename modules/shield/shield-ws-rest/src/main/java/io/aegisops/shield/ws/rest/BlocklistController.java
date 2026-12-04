package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.service.api.ShieldModule;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The blocklist from the dashboard: VIEWER and up read the active blocks, ADMIN blocks and unblocks by hand.
 * The AI blocks through gRPC (shield-ws-grpc), not here.
 */
@RestController
@RequestMapping("/api/v1/blocklist")
public class BlocklistController {

    private final ShieldModule shield;

    public BlocklistController(ShieldModule shield) {
        this.shield = shield;
    }

    /** Blocks that have not expired yet. */
    @GetMapping
    @PreAuthorize("hasRole('VIEWER')")
    public List<BlockedIp> listActive() {
        return shield.listActiveBlocks();
    }

    /** 201 with the block; blocking an IP that is already blocked there returns the existing block. */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BlockedIp> block(@Valid @RequestBody BlockRequest body, Authentication caller) {
        BlockedIp block = shield.blockIpManually(body.ip(), body.serverIdOrAll(), body.reason(),
                body.ttlOrPermanent(), caller.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(block);
    }

    /** 204; 404 if the IP is not blocked. Removes every active block of that IP. */
    @DeleteMapping("/{ip}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> unblock(@PathVariable("ip") String ip, Authentication caller) {
        shield.unblockIpManually(ip, caller.getName());
        return ResponseEntity.noContent().build();
    }
}
