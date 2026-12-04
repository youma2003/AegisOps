package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.dal.api.AnomalyRecordRepository;
import io.aegisops.shield.dal.api.AppUserRepository;
import io.aegisops.shield.dal.api.AuditEntryRepository;
import io.aegisops.shield.dal.api.BlockedIpRepository;
import io.aegisops.shield.dal.api.ProcessedRequestRepository;
import io.aegisops.shield.dal.api.ThresholdRuleRepository;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.ProcessedRequest;
import io.aegisops.shield.infra.ThresholdRule;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** In-memory versions of the DAL interfaces, with the same behaviour as shield-dal-jpa (sorting, uniqueness). */
final class InMemory {

    private InMemory() {
    }

    /** A clock the test moves by hand. */
    static final class TestClock extends Clock {
        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    static final class Rules implements ThresholdRuleRepository {
        final Map<UUID, ThresholdRule> rows = new LinkedHashMap<>();

        public ThresholdRule save(ThresholdRule r) {
            rows.put(r.id(), r);
            return r;
        }

        public Optional<ThresholdRule> findById(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        public List<ThresholdRule> findAll() {
            return List.copyOf(rows.values());
        }

        public void deleteById(UUID id) {
            rows.remove(id);
        }
    }

    static final class Users implements AppUserRepository {
        final Map<UUID, AppUser> rows = new LinkedHashMap<>();

        public AppUser save(AppUser u) {
            rows.put(u.id(), u);
            return u;
        }

        public Optional<AppUser> findById(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        public Optional<AppUser> findByUsername(String username) {
            return rows.values().stream().filter(u -> u.username().equals(username)).findFirst();
        }

        public List<AppUser> findAll() {
            return rows.values().stream().sorted(Comparator.comparing(AppUser::username)).toList();
        }
    }

    static final class Blocks implements BlockedIpRepository {
        final Map<UUID, BlockedIp> rows = new LinkedHashMap<>();

        public BlockedIp save(BlockedIp b) {
            rows.put(b.id(), b);
            return b;
        }

        public Optional<BlockedIp> findById(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        public List<BlockedIp> findActive(Instant now) {
            return rows.values().stream().filter(b -> b.isActive(now))
                    .sorted(Comparator.comparing(BlockedIp::blockedAt).reversed()).toList();
        }

        public List<BlockedIp> findActiveByIp(String ip, Instant now) {
            return findActive(now).stream().filter(b -> b.ip().equals(ip)).toList();
        }

        public void deleteById(UUID id) {
            rows.remove(id);
        }

        public List<BlockedIp> findExpired(Instant now) {
            return rows.values().stream().filter(b -> !b.isActive(now))
                    .sorted(Comparator.comparing(BlockedIp::expiresAt)).toList();
        }

        @Override
        public int deleteExpired(Instant now) {
            List<UUID> expired = rows.values().stream().filter(b -> !b.isActive(now)).map(BlockedIp::id).toList();
            expired.forEach(rows::remove);
            return expired.size();
        }
    }

    static final class Anomalies implements AnomalyRecordRepository {
        final Map<UUID, AnomalyRecord> rows = new LinkedHashMap<>();

        public AnomalyRecord save(AnomalyRecord a) {
            boolean duplicate = rows.values().stream()
                    .anyMatch(o -> o.anomalyId().equals(a.anomalyId()) && !o.id().equals(a.id()));
            if (duplicate) {
                throw new IllegalStateException("unique anomaly_id");
            }
            rows.put(a.id(), a);
            return a;
        }

        public Optional<AnomalyRecord> findById(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        public Optional<AnomalyRecord> findByAnomalyId(String anomalyId) {
            return rows.values().stream().filter(a -> a.anomalyId().equals(anomalyId)).findFirst();
        }

        public List<AnomalyRecord> findActiveByServerKey(String serverKey) {
            return rows.values().stream().filter(a -> a.isActive() && a.serverKey().equals(serverKey))
                    .sorted(Comparator.comparing(AnomalyRecord::detectedAt).reversed()).toList();
        }

        public int countBySuspectIpSince(String ip, Instant since) {
            return (int) rows.values().stream()
                    .filter(a -> !a.detectedAt().isBefore(since) && a.suspectIps().contains(ip)).count();
        }

        @Override
        public PageResult<AnomalyRecord> search(String serverKey, Instant from, PageQuery page) {
            List<AnomalyRecord> all = rows.values().stream()
                    .filter(a -> serverKey == null || a.serverKey().equals(serverKey))
                    .filter(a -> from == null || !a.detectedAt().isBefore(from))
                    .sorted(Comparator.comparing(AnomalyRecord::detectedAt).reversed()).toList();
            return PageResult.of(all.stream().skip(page.offset()).limit(page.size()).toList(), page, all.size());
        }
    }

    static final class Audit implements AuditEntryRepository {
        final List<AuditEntry> rows = new ArrayList<>();

        public AuditEntry append(AuditEntry e) {
            rows.add(e);
            return e;
        }

        public List<AuditEntry> findLatest(int limit) {
            return rows.stream().sorted(Comparator.comparing(AuditEntry::at).reversed()).limit(limit).toList();
        }

        @Override
        public PageResult<AuditEntry> search(String actor, String action, PageQuery page) {
            List<AuditEntry> all = rows.stream()
                    .filter(e -> actor == null || e.actor().equals(actor))
                    .filter(e -> action == null || e.action().equals(action))
                    .sorted(Comparator.comparing(AuditEntry::at).reversed()).toList();
            return PageResult.of(all.stream().skip(page.offset()).limit(page.size()).toList(), page, all.size());
        }

        List<String> actions() {
            return rows.stream().map(AuditEntry::action).toList();
        }

        AuditEntry last() {
            return rows.get(rows.size() - 1);
        }
    }

    static final class Processed implements ProcessedRequestRepository {
        final Map<String, ProcessedRequest> rows = new LinkedHashMap<>();

        public ProcessedRequest save(ProcessedRequest p) {
            if (rows.containsKey(p.idempotencyKey())) {
                throw new IllegalStateException("unique idempotency_key");
            }
            rows.put(p.idempotencyKey(), p);
            return p;
        }

        public Optional<ProcessedRequest> findByIdempotencyKey(String key) {
            return Optional.ofNullable(rows.get(key));
        }
    }
}
