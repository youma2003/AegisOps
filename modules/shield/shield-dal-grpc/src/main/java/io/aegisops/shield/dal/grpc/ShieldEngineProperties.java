package io.aegisops.shield.dal.grpc;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code aegisops.shield.engine.*}: where the Quarkus shield-engine listens (docs/conventions.md: HTTP + gRPC on 8083).
 *
 * @param address       {@code host:port}, as {@code ENGINE_GRPC_ADDR} in .env ({@code shield-engine:8083} in docker compose)
 * @param deadline      how long one call may take before it fails
 * @param internalToken sent as gRPC metadata {@code x-internal-token} when set ({@code AEGIS_INTERNAL_TOKEN}, never Git)
 */
@ConfigurationProperties("aegisops.shield.engine")
public record ShieldEngineProperties(
        @DefaultValue("localhost:8083") String address,
        @DefaultValue("3s") Duration deadline,
        String internalToken) {
}
