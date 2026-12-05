package io.aegisops.telemetry.service.grpc.cli;

import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.proto.v1.InfraControlServiceGrpc;
import io.aegisops.telemetry.api.TelemetryModule;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.time.Duration;

/**
 * Gives any Spring Boot app that has this jar a {@link TelemetryModule} talking to telemetry-app over gRPC.
 * <pre>
 * aegis.telemetry.grpc.address      host:port of telemetry-app's gRPC (default localhost:9191; in compose telemetry-app:9191)
 * aegis.telemetry.grpc.deadline-ms  per-call deadline (default 5000)
 * aegis.grpc.internal-token         the shared x-internal-token, same value as in telemetry-app
 * </pre>
 * Backs off when the app already has a TelemetryModule (e.g. commander's simulated peers in demo mode).
 * The channel connects lazily: the app starts even if telemetry is down; calls then fail with 503.
 */
@AutoConfiguration
@ConditionalOnMissingBean(TelemetryModule.class)
public class TelemetryGrpcClientAutoConfiguration {

    /**
     * defaultCandidate = false: the channel is this client's plumbing, not a bean for anyone asking for "a ManagedChannel".
     * Without it, an app holding another gRPC client (commander also has shield's, which injects ManagedChannel by type)
     * finds two channels and fails to start. Only our own bean below receives it, by name.
     */
    @Bean(destroyMethod = "shutdownNow", defaultCandidate = false)
    ManagedChannel telemetryChannel(@Value("${aegis.telemetry.grpc.address:localhost:9191}") String address,
                                    @Value("${aegis.grpc.internal-token:}") String internalToken) {
        return ManagedChannelBuilder.forTarget(address)
                .usePlaintext()
                .intercept(outgoingMetadata(internalToken))
                .build();
    }

    @Bean
    TelemetryModule telemetryModule(@Qualifier("telemetryChannel") ManagedChannel telemetryChannel,
                                    @Value("${aegis.telemetry.grpc.deadline-ms:5000}") long deadlineMs) {
        return new GrpcTelemetryModule(InfraControlServiceGrpc.newBlockingStub(telemetryChannel),
                Duration.ofMillis(deadlineMs));
    }

    /** Adds x-internal-token and the caller's x-trace-id (from the MDC, read on the calling thread) to every call. */
    public static ClientInterceptor outgoingMetadata(String internalToken) {
        Metadata.Key<String> token = Metadata.Key.of(Headers.INTERNAL_TOKEN, Metadata.ASCII_STRING_MARSHALLER);
        Metadata.Key<String> trace = Metadata.Key.of(TraceIds.GRPC_KEY, Metadata.ASCII_STRING_MARSHALLER);
        return new ClientInterceptor() {
            @Override
            public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
                String traceId = TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY));
                return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, options)) {
                    @Override
                    public void start(Listener<R> listener, Metadata headers) {
                        if (internalToken != null && !internalToken.isBlank()) {
                            headers.put(token, internalToken);
                        }
                        headers.put(trace, traceId);
                        super.start(listener, headers);
                    }
                };
            }
        };
    }
}
