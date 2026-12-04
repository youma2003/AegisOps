package io.aegisops.shield.ws.grpc;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code aegisops.shield.grpc.*}: the gRPC server of shield (ShieldService).
 *
 * @param enabled       start the server (true by default)
 * @param port          9192 by default (docs/conventions.md); 0 = any free port (tests)
 * @param internalToken shared secret every caller must send as {@code x-internal-token} (AEGIS_INTERNAL_TOKEN);
 *                      blank = no check (local runs only; a warning is logged at startup)
 */
@ConfigurationProperties("aegisops.shield.grpc")
public record ShieldGrpcProperties(@DefaultValue("true") boolean enabled,
                                   @DefaultValue("9192") int port,
                                   String internalToken) {

    public ShieldGrpcProperties {
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("aegisops.shield.grpc.port must be 0..65535, was " + port);
        }
    }

    public boolean tokenRequired() {
        return internalToken != null && !internalToken.isBlank();
    }
}
