package io.aegisops.shield.engine.detect;

import java.time.Instant;
import java.util.Map;

/**
 * One TrafficSampleEvent: how many requests each source IP sent to a server during
 * [{@code windowStart}, {@code windowStart + windowSeconds}).
 */
public record TrafficSample(String serverId, Instant windowStart, int windowSeconds, Map<String, Long> requestsByIp,
                            String traceId) {

    public TrafficSample {
        if (windowSeconds < 1) {
            throw new IllegalArgumentException("windowSeconds must be at least 1, was " + windowSeconds);
        }
        requestsByIp = Map.copyOf(requestsByIp);
    }

    /** The end of the sample: the time it describes. */
    Instant at() {
        return windowStart.plusSeconds(windowSeconds);
    }
}
