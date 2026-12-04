package io.aegisops.telemetry.dal.grpc;

import io.aegisops.proto.v1.ProbeServiceGrpc;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Wires the {@link ProbeGateway} to the Go probe.
 *
 * <pre>
 * aegis.probe.address      host:port of the probe's gRPC server (default localhost:50051; in compose aegis-probe:50051)
 * aegis.probe.deadline-ms  per-call deadline (default 3000)
 * </pre>
 * The channel connects lazily: the app starts even if the probe is not up yet; calls then fail with 503.
 */
@Configuration(proxyBeanMethods = false)
public class ProbeGrpcConfig {

    @Bean(destroyMethod = "shutdownNow")
    ManagedChannel probeChannel(@Value("${aegis.probe.address:localhost:50051}") String address) {
        return ManagedChannelBuilder.forTarget(address).usePlaintext().build();
    }

    @Bean
    ProbeGateway probeGateway(ManagedChannel probeChannel, @Value("${aegis.probe.deadline-ms:3000}") long deadlineMs) {
        return new GrpcProbeGateway(ProbeServiceGrpc.newBlockingStub(probeChannel), Duration.ofMillis(deadlineMs));
    }
}
