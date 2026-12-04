package io.aegisops.shield.engine.detect;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.OptionalDouble;

/** Timestamped values of one metric of one server, oldest first. Not thread-safe: the caller locks. */
final class SlidingWindow {

    private record Point(Instant at, double value) {
    }

    private final Deque<Point> points = new ArrayDeque<>();

    void add(Instant at, double value) {
        points.addLast(new Point(at, value));
    }

    /** Forgets every point older than {@code keep} before {@code latest}. */
    void evictBefore(Instant latest, Duration keep) {
        Instant limit = latest.minus(keep);
        while (!points.isEmpty() && points.peekFirst().at().isBefore(limit)) {
            points.removeFirst();
        }
    }

    /** Average of the points in (latest - window, latest]. */
    OptionalDouble average(Instant latest, Duration window) {
        Instant from = latest.minus(window);
        double sum = 0;
        int n = 0;
        for (Iterator<Point> it = points.descendingIterator(); it.hasNext(); ) {
            Point p = it.next();
            if (!p.at().isAfter(from)) {
                break;
            }
            sum += p.value();
            n++;
        }
        return n == 0 ? OptionalDouble.empty() : OptionalDouble.of(sum / n);
    }

    /** Least-squares slope of the points in (latest - window, latest], per minute; needs 3 points. */
    OptionalDouble slopePerMinute(Instant latest, Duration window) {
        Instant from = latest.minus(window);
        double n = 0, sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (Point p : points) {
            if (!p.at().isAfter(from)) {
                continue;
            }
            double x = Duration.between(from, p.at()).toMillis() / 60_000.0;
            n++;
            sx += x;
            sy += p.value();
            sxx += x * x;
            sxy += x * p.value();
        }
        double denominator = n * sxx - sx * sx;
        if (n < 3 || denominator == 0) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of((n * sxy - sx * sy) / denominator);
    }
}
