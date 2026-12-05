package io.aegisops.telemetry.service.grpc.cli;

import io.aegisops.telemetry.api.TelemetryModule;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * The client lives in other teams' apps (commander), next to other gRPC clients: it must not get in their way.
 * Found in the first full-chain run: commander-app failed to start because shield's client asks for "the"
 * ManagedChannel by type and found ours as well.
 */
class TelemetryGrpcClientAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TelemetryGrpcClientAutoConfiguration.class));

    /** Stands for shield-service-grpc-cli: its own channel, injected by type. */
    @Configuration(proxyBeanMethods = false)
    static class AnotherGrpcClient {
        @Bean(destroyMethod = "shutdownNow")
        ManagedChannel shieldChannel() {
            return ManagedChannelBuilder.forTarget("localhost:9192").usePlaintext().build();
        }

        @Bean
        ChannelUser channelUser(ManagedChannel byType) {
            return new ChannelUser(byType);
        }
    }

    record ChannelUser(ManagedChannel channel) {}

    @Test
    void nextToAnotherGrpcClient_bothStart_andTheOtherOneKeepsItsOwnChannel() {
        runner.withUserConfiguration(AnotherGrpcClient.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(TelemetryModule.class);
            assertThat(context.getBean(ChannelUser.class).channel()).isSameAs(context.getBean("shieldChannel"));
        });
    }

    @Test
    void alone_givesARemoteTelemetryModule() {
        runner.run(context -> assertThat(context.getBean(TelemetryModule.class))
                .isInstanceOf(GrpcTelemetryModule.class));
    }

    @Test
    void appAlreadyHasATelemetryModule_backsOff() {
        TelemetryModule own = mock(TelemetryModule.class);
        runner.withBean(TelemetryModule.class, () -> own).run(context -> {
            assertThat(context.getBean(TelemetryModule.class)).isSameAs(own);
            assertThat(context).doesNotHaveBean("telemetryChannel");
        });
    }
}
