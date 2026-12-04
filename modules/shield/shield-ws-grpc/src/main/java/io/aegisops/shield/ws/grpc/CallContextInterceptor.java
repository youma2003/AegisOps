package io.aegisops.shield.ws.grpc;

import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.infra.trace.TraceIds;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Runs before every ShieldService call, like core-ws's filters do for REST:
 * <ol>
 *   <li>refuses the call with UNAUTHENTICATED when the {@code x-internal-token} metadata is missing or wrong
 *       (only callers inside the platform know AEGIS_INTERNAL_TOKEN);</li>
 *   <li>reuses the caller's {@code x-trace-id} (or creates one) and puts it in the MDC for the whole call, so the
 *       logs, the audit lines and the Kafka events of the call carry the AI's trace id; it is sent back too.</li>
 * </ol>
 * gRPC may run each step of a call on a different thread, so the MDC is set around every step, not once.
 */
public class CallContextInterceptor implements ServerInterceptor {

    static final Metadata.Key<String> TRACE_ID = Metadata.Key.of(TraceIds.GRPC_KEY, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> INTERNAL_TOKEN =
            Metadata.Key.of(Headers.INTERNAL_TOKEN, Metadata.ASCII_STRING_MARSHALLER);

    private final byte[] expectedToken;

    /** @param internalToken blank = no token check */
    public CallContextInterceptor(String internalToken) {
        this.expectedToken = internalToken == null || internalToken.isBlank()
                ? null : internalToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                       ServerCallHandler<Q, R> next) {
        if (expectedToken != null && !tokenMatches(headers.get(INTERNAL_TOKEN))) {
            call.close(Status.UNAUTHENTICATED.withDescription("missing or wrong " + Headers.INTERNAL_TOKEN),
                    new Metadata());
            return new ServerCall.Listener<>() {
            };
        }
        String traceId = TraceIds.reuseOrCreate(headers.get(TRACE_ID));
        ServerCall<Q, R> withTraceBack = new io.grpc.ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override
            public void sendHeaders(Metadata responseHeaders) {
                responseHeaders.put(TRACE_ID, traceId);
                super.sendHeaders(responseHeaders);
            }
        };
        return new WithTraceId<>(inMdc(traceId, () -> next.startCall(withTraceBack, headers)), traceId);
    }

    private boolean tokenMatches(String sent) {
        // Constant-time: the comparison must not tell how many first characters were right.
        return sent != null && MessageDigest.isEqual(expectedToken, sent.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T inMdc(String traceId, java.util.function.Supplier<T> step) {
        MDC.put(TraceIds.MDC_KEY, traceId);
        try {
            return step.get();
        } finally {
            MDC.remove(TraceIds.MDC_KEY);
        }
    }

    private static final class WithTraceId<Q> extends SimpleForwardingServerCallListener<Q> {

        private final String traceId;

        WithTraceId(ServerCall.Listener<Q> delegate, String traceId) {
            super(delegate);
            this.traceId = traceId;
        }

        @Override
        public void onMessage(Q message) {
            inMdc(traceId, () -> { super.onMessage(message); return null; });
        }

        @Override
        public void onHalfClose() {
            inMdc(traceId, () -> { super.onHalfClose(); return null; });
        }

        @Override
        public void onCancel() {
            inMdc(traceId, () -> { super.onCancel(); return null; });
        }

        @Override
        public void onComplete() {
            inMdc(traceId, () -> { super.onComplete(); return null; });
        }

        @Override
        public void onReady() {
            inMdc(traceId, () -> { super.onReady(); return null; });
        }
    }
}
