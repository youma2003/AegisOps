package io.aegisops.shield.service.grpc.cli;

import io.aegisops.shield.service.api.ShieldModule;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * Gives the app a {@link ShieldModule} that calls shield-app over gRPC, unless the app already has one
 * (the local ShieldModuleImpl, in shield-app itself or the monolith). The channel connects lazily, so the
 * app starts even when shield is not up yet.
 */
@AutoConfiguration
@EnableConfigurationProperties(ShieldClientProperties.class)
@ConditionalOnMissingBean(ShieldModule.class)
public class ShieldGrpcClientAutoConfiguration {

    @Bean(destroyMethod = "shutdownNow")
    public ManagedChannel shieldChannel(ShieldClientProperties properties) {
        return Grpc.newChannelBuilder(properties.address(), InsecureChannelCredentials.create()).build();
    }

    @Bean
    public ShieldModule shieldModule(ManagedChannel shieldChannel, ShieldClientProperties properties,
                                     ObjectProvider<Clock> clock) {
        return new GrpcShieldModuleClient(shieldChannel, properties, clock.getIfAvailable(Clock::systemUTC));
    }
}
