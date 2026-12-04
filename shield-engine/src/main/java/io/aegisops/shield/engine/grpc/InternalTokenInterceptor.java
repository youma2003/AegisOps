package io.aegisops.shield.engine.grpc;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.quarkus.grpc.GlobalInterceptor;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

/**
 * Only the platform may change the engine's rules: every gRPC call must carry {@code x-internal-token} equal to
 * AEGIS_INTERNAL_TOKEN (compared in constant time). With no token configured (local runs) nothing is checked.
 */
@GlobalInterceptor
@ApplicationScoped
public class InternalTokenInterceptor implements ServerInterceptor {

    static final Metadata.Key<String> INTERNAL_TOKEN =
            Metadata.Key.of("x-internal-token", Metadata.ASCII_STRING_MARSHALLER);
    private static final Logger log = Logger.getLogger(InternalTokenInterceptor.class);

    private final byte[] expected;

    public InternalTokenInterceptor(
            @ConfigProperty(name = "aegisops.engine.internal-token") Optional<String> token) {
        this.expected = token.filter(t -> !t.isBlank()).map(t -> t.getBytes(StandardCharsets.UTF_8)).orElse(null);
        if (expected == null) {
            log.warn("aegisops.engine.internal-token is empty: gRPC calls are accepted without x-internal-token. "
                    + "Set AEGIS_INTERNAL_TOKEN outside local runs.");
        }
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                       ServerCallHandler<Q, R> next) {
        if (expected != null) {
            String sent = headers.get(INTERNAL_TOKEN);
            if (sent == null || !MessageDigest.isEqual(expected, sent.getBytes(StandardCharsets.UTF_8))) {
                call.close(Status.UNAUTHENTICATED.withDescription("missing or wrong x-internal-token"), new Metadata());
                return new ServerCall.Listener<>() {
                };
            }
        }
        return next.startCall(call, headers);
    }
}
