package io.aegisops.shield.dal.grpc;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The channel to shield-engine. Plaintext: the engine is only reachable on the internal docker network, and every call
 * carries the internal token. Picked up by shield-app's component scan (package io.aegisops.shield).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ShieldEngineProperties.class)
public class ShieldEngineGrpcConfiguration {

    /** Connects lazily, on the first call, so the app starts even while the engine is down. */
    @Bean(destroyMethod = "shutdownNow")
    ManagedChannel shieldEngineChannel(ShieldEngineProperties properties) {
        return ManagedChannelBuilder.forTarget(properties.address())
                .usePlaintext()
                .build();
    }
}
