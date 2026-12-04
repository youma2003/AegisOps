package io.aegisops.shield.service.grpc.cli;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code aegisops.shield.client.*}: where commander finds shield's gRPC ShieldService.
 * <pre>
 * aegisops.shield.client.address=${SHIELD_GRPC_ADDR:localhost:9192}
 * aegisops.shield.client.internal-token=${AEGIS_INTERNAL_TOKEN:}
 * </pre>
 *
 * @param address       {@code host:port}
 * @param deadline      longest wait for one call, 3 s by default
 * @param internalToken sent as {@code x-internal-token} on every call
 */
@ConfigurationProperties("aegisops.shield.client")
public record ShieldClientProperties(@DefaultValue("localhost:9192") String address,
                                     @DefaultValue("3s") Duration deadline,
                                     String internalToken) {

    public ShieldClientProperties {
        if (address == null || address.isBlank()) {
            throw new IllegalArgumentException("aegisops.shield.client.address is required (host:port)");
        }
        if (deadline == null || deadline.isZero() || deadline.isNegative()) {
            throw new IllegalArgumentException("aegisops.shield.client.deadline must be positive");
        }
    }
}
