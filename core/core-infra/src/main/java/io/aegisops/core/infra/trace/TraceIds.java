package io.aegisops.core.infra.trace;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Names and format of the trace id that follows a request through HTTP, gRPC, Kafka and the logs.
 * Created by the TraceIdFilter (core-ws) or reused from the incoming {@link #HTTP_HEADER}.
 */
public final class TraceIds {

    /** HTTP header, e.g. {@code X-Trace-Id: a1b2c3d4e5f6}. */
    public static final String HTTP_HEADER = "X-Trace-Id";
    /** gRPC metadata key. */
    public static final String GRPC_KEY = "x-trace-id";
    /** Kafka record header (also copied in the event envelope). */
    public static final String KAFKA_HEADER = "x-trace-id";
    /** MDC key used by Logback. */
    public static final String MDC_KEY = "traceId";

    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{12,32}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private TraceIds() {
    }

    /** A new random trace id: 12 lowercase hex characters. */
    public static String newTraceId() {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** {@code true} if an incoming id can be reused as is (12 to 32 lowercase hex characters). */
    public static boolean isValid(String traceId) {
        return traceId != null && FORMAT.matcher(traceId).matches();
    }

    /** Reuse the incoming id when it is valid, otherwise create a new one. */
    public static String reuseOrCreate(String incoming) {
        return isValid(incoming) ? incoming : newTraceId();
    }
}
