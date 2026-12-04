package io.aegisops.telemetry.ws.grpc;

import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.infra.trace.TraceIds;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Metadata rules between our services (conventions.md): {@code x-internal-token} must match, {@code x-trace-id} is
 * kept for the logs. The trace id travels in the gRPC {@link Context}, because the handler may run on another thread
 * than the interceptor (so the MDC cannot be set here).
 */
public final class GrpcServerInterceptors {

    static final Context.Key<String> TRACE_ID = Context.key("aegis-trace-id");
    static final Metadata.Key<String> TOKEN = Metadata.Key.of(Headers.INTERNAL_TOKEN, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> TRACE = Metadata.Key.of(TraceIds.GRPC_KEY, Metadata.ASCII_STRING_MARSHALLER);

    private GrpcServerInterceptors() {
    }

    /** Refuses any call without the right token (UNAUTHENTICATED). A blank expected token refuses everything. */
    public static ServerInterceptor internalToken(String expected) {
        byte[] expectedBytes = expected == null ? new byte[0] : expected.getBytes(StandardCharsets.UTF_8);
        return new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                              ServerCallHandler<Q, R> next) {
                String given = headers.get(TOKEN);
                boolean ok = expectedBytes.length > 0 && given != null
                        && MessageDigest.isEqual(expectedBytes, given.getBytes(StandardCharsets.UTF_8));
                if (!ok) {
                    call.close(Status.UNAUTHENTICATED.withDescription("Missing or wrong " + Headers.INTERNAL_TOKEN),
                            new Metadata());
                    return new ServerCall.Listener<>() {
                    };
                }
                return next.startCall(call, headers);
            }
        };
    }

    public static ServerInterceptor traceId() {
        return new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                              ServerCallHandler<Q, R> next) {
                Context ctx = Context.current().withValue(TRACE_ID, TraceIds.reuseOrCreate(headers.get(TRACE)));
                return Contexts.interceptCall(ctx, call, headers, next);
            }
        };
    }
}
