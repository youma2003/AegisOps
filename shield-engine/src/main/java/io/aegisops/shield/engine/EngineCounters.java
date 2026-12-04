package io.aegisops.shield.engine;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The numbers of GetEngineStats: telemetry events per second (average of the last 10 s) and alerts of the last hour.
 * Wall-clock time here (unlike the detector): it describes the engine's own activity.
 */
public class EngineCounters {

    private static final int RATE_SECONDS = 10;
    private static final Duration ALERT_WINDOW = Duration.ofHours(1);

    private final Clock clock;
    /** Events per second, one slot per second of the last {@value #RATE_SECONDS} seconds. */
    private final long[] slots = new long[RATE_SECONDS];
    private final long[] slotSecond = new long[RATE_SECONDS];
    private final Deque<Instant> alerts = new ArrayDeque<>();

    public EngineCounters(Clock clock) {
        this.clock = clock;
    }

    public synchronized void eventReceived() {
        long second = clock.instant().getEpochSecond();
        int i = (int) Math.floorMod(second, RATE_SECONDS);
        if (slotSecond[i] != second) {
            slotSecond[i] = second;
            slots[i] = 0;
        }
        slots[i]++;
    }

    public synchronized void alertSent() {
        alerts.addLast(clock.instant());
    }

    /** Average over the last full seconds (the current second is still filling up). */
    public synchronized long eventsPerSec() {
        long now = clock.instant().getEpochSecond();
        long sum = 0;
        for (int i = 0; i < RATE_SECONDS; i++) {
            if (slotSecond[i] < now && slotSecond[i] >= now - RATE_SECONDS) {
                sum += slots[i];
            }
        }
        return Math.round(sum / (double) RATE_SECONDS);
    }

    public synchronized long alertsLastHour() {
        Instant limit = clock.instant().minus(ALERT_WINDOW);
        while (!alerts.isEmpty() && alerts.peekFirst().isBefore(limit)) {
            alerts.removeFirst();
        }
        return alerts.size();
    }
}
