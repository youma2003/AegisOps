package io.aegisops.shield.engine.detect;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The detection core, free of any framework: telemetry in, {@link Detection}s out.
 * <ul>
 *   <li><b>Rules</b> come from shield-app (SyncRules). A rule compares the average of its metric over its sliding
 *       window with its threshold; {@code mem_slope} uses the slope of memory instead of an average.</li>
 *   <li><b>rps_per_ip</b> is computed per source IP from the traffic samples. IPs already on the blocklist
 *       (SyncBlocklist) are not suspects any more: once the AI has blocked the attackers, the alert stops.</li>
 *   <li>A server that reports {@code status = DOWN} raises SERVER_DOWN (CRITICAL) without any rule
 *       (rule id {@value #SERVER_DOWN_RULE}).</li>
 *   <li><b>No alert storm:</b> a rule alerts once when its condition starts on a server, again only after the
 *       condition cleared, and never twice within the cooldown. Exception: an attacker IP that was in no alert
 *       of the episode yet gives a new alert (after the cooldown), or nobody would ever block it.</li>
 *   <li>A rule waits until the server has been observed for half its window, so one spike at startup is not
 *       an anomaly.</li>
 * </ul>
 * Time is the data's time (the events' timestamps), never the wall clock: replays and tests are deterministic.
 * Thread-safe: one lock per server; rules and blocklist are swapped as a whole.
 */
public class Detector {

    public static final String SERVER_DOWN_RULE = "builtin-server-down";

    /** Data kept per server beyond the longest rule window. */
    private static final Duration KEEP_MARGIN = Duration.ofSeconds(5);
    private static final Duration DEFAULT_KEEP = Duration.ofSeconds(60);

    /** What a sync did. */
    public enum SyncResult { APPLIED, STALE }

    private record RuleBook(long version, List<Rule> rules, Duration keep) {
    }

    private record IpBlocklist(long version, Set<String> ips) {
    }

    private final Duration cooldown;
    private final int maxSuspectIps;
    private volatile RuleBook ruleBook = new RuleBook(0, List.of(), DEFAULT_KEEP);
    private volatile IpBlocklist blocklist = new IpBlocklist(0, Set.of());
    private final Map<String, ServerState> servers = new ConcurrentHashMap<>();

    public Detector(Duration cooldown, int maxSuspectIps) {
        this.cooldown = Objects.requireNonNull(cooldown, "cooldown");
        if (maxSuspectIps < 1) {
            throw new IllegalArgumentException("maxSuspectIps must be at least 1");
        }
        this.maxSuspectIps = maxSuspectIps;
    }

    // ---- Syncs from shield-app: the whole set each time, an older version than the current one is ignored ----

    public synchronized SyncResult replaceRules(long version, List<Rule> rules) {
        if (version < ruleBook.version()) {
            return SyncResult.STALE;
        }
        Duration longest = rules.stream().map(Rule::window).max(Comparator.naturalOrder()).orElse(DEFAULT_KEEP);
        ruleBook = new RuleBook(version, List.copyOf(rules), longest.plus(KEEP_MARGIN));
        return SyncResult.APPLIED;
    }

    public synchronized SyncResult replaceBlocklist(long version, Set<String> ips) {
        if (version < blocklist.version()) {
            return SyncResult.STALE;
        }
        blocklist = new IpBlocklist(version, Set.copyOf(ips));
        return SyncResult.APPLIED;
    }

    public long rulesVersion() {
        return ruleBook.version();
    }

    public long blocklistVersion() {
        return blocklist.version();
    }

    public int ruleCount() {
        return ruleBook.rules().size();
    }

    // ---- Telemetry ----

    public List<Detection> onMetric(MetricSample sample) {
        RuleBook book = ruleBook;
        ServerState state = servers.computeIfAbsent(sample.serverId(), id -> new ServerState());
        synchronized (state) {
            state.addMetric(sample, book.keep());
            List<Detection> found = new ArrayList<>();
            for (Rule rule : book.rules()) {
                if (rule.metric() == EngineMetric.RPS_PER_IP) {
                    continue;
                }
                OptionalDouble observed = state.observedLongEnough(state.firstMetricAt, sample.at(), rule)
                        ? state.hostValue(rule, sample.at())
                        : OptionalDouble.empty();
                boolean breached = observed.isPresent() && rule.breached(observed.getAsDouble());
                if (state.shouldAlert(rule.ruleId(), breached, sample.at(), cooldown)) {
                    found.add(detection(sample.serverId(), rule.anomalyType(), rule.severity(), sample.at(),
                            rule.ruleId(), rule.metric().wire(), observed.getAsDouble(), rule.value(), rule.windowS(),
                            List.of(), sample.traceId()));
                }
            }
            boolean down = "DOWN".equals(sample.status());
            if (state.shouldAlert(SERVER_DOWN_RULE, down, sample.at(), cooldown)) {
                found.add(detection(sample.serverId(), "SERVER_DOWN", "CRITICAL", sample.at(), SERVER_DOWN_RULE,
                        "status", 0, 0, null, List.of(), sample.traceId()));
            }
            return found;
        }
    }

    public List<Detection> onTraffic(TrafficSample sample) {
        RuleBook book = ruleBook;
        Set<String> blocked = blocklist.ips();
        ServerState state = servers.computeIfAbsent(sample.serverId(), id -> new ServerState());
        synchronized (state) {
            state.addTraffic(sample, book.keep());
            List<Detection> found = new ArrayList<>();
            for (Rule rule : book.rules()) {
                if (rule.metric() != EngineMetric.RPS_PER_IP) {
                    continue;
                }
                List<Map.Entry<String, Double>> suspects = state.observedLongEnough(state.firstTrafficAt, sample.at(), rule)
                        ? offenders(state, rule, sample.at(), rule.window(), blocked)
                        : List.of();
                List<String> ips = suspects.isEmpty() ? List.of()
                        : suspectIps(suspects, offenders(state, rule, sample.at(), rule.window().dividedBy(2), blocked));
                if (state.shouldAlertOnIps(rule.ruleId(), ips, sample.at(), cooldown)) {
                    found.add(detection(sample.serverId(), rule.anomalyType(), rule.severity(), sample.at(),
                            rule.ruleId(), rule.metric().wire(), suspects.getFirst().getValue(), rule.value(),
                            rule.windowS(), ips, sample.traceId()));
                }
            }
            return found;
        }
    }

    /** The IPs that break the rule over the given time and are not blocked yet, biggest senders first. */
    private static List<Map.Entry<String, Double>> offenders(ServerState state, Rule rule, Instant at,
                                                             Duration over, Set<String> blocked) {
        return state.ratePerIp(at, over).entrySet().stream()
                .filter(e -> rule.breached(e.getValue()) && !blocked.contains(e.getKey()))
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .toList();
    }

    /**
     * Who goes into the alert: the IPs above the threshold over the whole window, then those above it over the last
     * half. Attackers that start together cross the window's average a second apart; the alert is sent when the
     * first one does, and must name the others too.
     */
    private List<String> suspectIps(List<Map.Entry<String, Double>> wholeWindow,
                                    List<Map.Entry<String, Double>> lastHalf) {
        return Stream.concat(wholeWindow.stream(), lastHalf.stream())
                .map(Map.Entry::getKey).distinct().limit(maxSuspectIps).toList();
    }

    private static Detection detection(String serverId, String type, String severity, Instant at, String ruleId,
                                       String metric, double observed, double threshold, Integer windowS,
                                       List<String> suspects, String traceId) {
        String anomalyId = "an-" + UUID.randomUUID().toString().substring(0, 13).replace("-", "");
        return new Detection(anomalyId, serverId, type, severity, at, ruleId, metric, round(observed), threshold,
                windowS, suspects, traceId);
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    /** The windows and alert state of one server. */
    private static final class ServerState {

        private final Map<EngineMetric, SlidingWindow> host = new EnumMap<>(EngineMetric.class);
        private final Deque<TrafficSample> traffic = new ArrayDeque<>();
        private final Set<String> firing = new HashSet<>();
        /** Per rule: the IPs already named in an alert of the current episode. */
        private final Map<String, Set<String>> reportedIps = new HashMap<>();
        private final Map<String, Instant> lastAlert = new HashMap<>();
        private Instant firstMetricAt;
        private Instant firstTrafficAt;

        void addMetric(MetricSample s, Duration keep) {
            if (firstMetricAt == null) {
                firstMetricAt = s.at();
            }
            for (EngineMetric m : List.of(EngineMetric.CPU_PERCENT, EngineMetric.MEM_PERCENT,
                    EngineMetric.LATENCY_MS, EngineMetric.ERROR_RATE)) {
                SlidingWindow w = host.computeIfAbsent(m, k -> new SlidingWindow());
                w.add(s.at(), s.value(m));
                w.evictBefore(s.at(), keep);
            }
        }

        void addTraffic(TrafficSample s, Duration keep) {
            if (firstTrafficAt == null) {
                firstTrafficAt = s.at();
            }
            traffic.addLast(s);
            Instant limit = s.at().minus(keep);
            while (!traffic.isEmpty() && traffic.peekFirst().at().isBefore(limit)) {
                traffic.removeFirst();
            }
        }

        boolean observedLongEnough(Instant first, Instant latest, Rule rule) {
            return first != null && !first.isAfter(latest.minus(rule.window().dividedBy(2)));
        }

        OptionalDouble hostValue(Rule rule, Instant latest) {
            if (rule.metric() == EngineMetric.MEM_SLOPE) {
                return host.get(EngineMetric.MEM_PERCENT).slopePerMinute(latest, rule.window());
            }
            return host.get(rule.metric()).average(latest, rule.window());
        }

        /** Requests per second of each IP over (latest - window, latest]; an IP absent from a sample sent 0. */
        Map<String, Double> ratePerIp(Instant latest, Duration window) {
            Instant from = latest.minus(window);
            Map<String, Long> requests = new HashMap<>();
            long seconds = 0;
            for (TrafficSample s : traffic) {
                if (s.at().isAfter(from)) {
                    seconds += s.windowSeconds();
                    s.requestsByIp().forEach((ip, n) -> requests.merge(ip, n, Long::sum));
                }
            }
            Map<String, Double> rates = new HashMap<>();
            if (seconds > 0) {
                long total = seconds;
                requests.forEach((ip, n) -> rates.put(ip, (double) n / total));
            }
            return rates;
        }

        /** Like {@link #shouldAlert}, but an IP not reported yet in this episode is a reason to alert again. */
        boolean shouldAlertOnIps(String key, List<String> ips, Instant at, Duration cooldown) {
            if (ips.isEmpty()) {
                reportedIps.remove(key);
            } else if (!reportedIps.getOrDefault(key, Set.of()).containsAll(ips)) {
                firing.remove(key);
            }
            boolean alert = shouldAlert(key, !ips.isEmpty(), at, cooldown);
            if (alert) {
                reportedIps.computeIfAbsent(key, k -> new HashSet<>()).addAll(ips);
            }
            return alert;
        }

        /** Once per episode of the condition, and not twice within the cooldown. */
        boolean shouldAlert(String key, boolean breached, Instant at, Duration cooldown) {
            if (!breached) {
                firing.remove(key);
                return false;
            }
            if (firing.contains(key)) {
                return false;
            }
            Instant last = lastAlert.get(key);
            if (last != null && at.isBefore(last.plus(cooldown))) {
                return false;
            }
            firing.add(key);
            lastAlert.put(key, at);
            return true;
        }
    }
}
