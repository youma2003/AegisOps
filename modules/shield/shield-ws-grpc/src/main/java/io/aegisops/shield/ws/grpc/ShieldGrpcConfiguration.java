package io.aegisops.shield.ws.grpc;

import io.aegisops.shield.service.api.ShieldModule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Serves ShieldService when {@code aegisops.shield.grpc.enabled} is true (the default). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ShieldGrpcProperties.class)
@ConditionalOnBooleanProperty(name = "aegisops.shield.grpc.enabled", matchIfMissing = true)
public class ShieldGrpcConfiguration {

    @Bean
    public ShieldGrpcService shieldGrpcService(ShieldModule shield) {
        return new ShieldGrpcService(shield);
    }

    @Bean
    public ShieldGrpcServer shieldGrpcServer(ShieldGrpcProperties properties, ShieldGrpcService service) {
        return new ShieldGrpcServer(properties, service);
    }
}
