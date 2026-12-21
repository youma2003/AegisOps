package io.aegisops.shield.service.impl;

import io.aegisops.shield.dal.api.FirewallEventPublisher;
import io.aegisops.shield.dal.api.ShieldEngineGateway;
import io.aegisops.shield.service.impl.crud.AnomalyRecordCrudService;
import io.aegisops.shield.service.impl.crud.AppUserCrudService;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import io.aegisops.shield.service.impl.crud.BlockedIpCrudService;
import io.aegisops.shield.service.impl.crud.ProcessedRequestCrudService;
import io.aegisops.shield.service.impl.crud.ThresholdRuleCrudService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.mockito.Mockito.mock;

/**
 * The whole shield service layer wired by hand, as Spring would, on in-memory repositories.
 * The engine gateway and the Kafka publisher are Mockito mocks, so tests can check what was sent.
 * No transaction runs here, so after-commit actions run right away.
 */
final class ShieldFixture {

    static final Instant T0 = Instant.parse("2026-11-09T14:00:00Z");
    static final String SECRET = "test-secret-that-is-at-least-32-bytes-long!";

    final InMemory.TestClock clock = new InMemory.TestClock(T0);

    final InMemory.Rules ruleRows = new InMemory.Rules();
    final InMemory.Users userRows = new InMemory.Users();
    final InMemory.Blocks blockRows = new InMemory.Blocks();
    final InMemory.Anomalies anomalyRows = new InMemory.Anomalies();
    final InMemory.Audit auditRows = new InMemory.Audit();
    final InMemory.Processed processedRows = new InMemory.Processed();

    final ShieldEngineGateway engineGateway = mock(ShieldEngineGateway.class);
    final FirewallEventPublisher events = mock(FirewallEventPublisher.class);

    /** Strength 4: the lowest BCrypt cost, so tests stay fast. */
    final PasswordEncoder passwords = new BCryptPasswordEncoder(4);
    final JwtProperties jwtProperties = new JwtProperties(SECRET, Duration.ofHours(1), "aegisops");

    final AuditEntryCrudService audit = new AuditEntryCrudService(auditRows, clock);
    final ThresholdRuleCrudService ruleCrud = new ThresholdRuleCrudService(ruleRows);
    final BlockedIpCrudService blockCrud = new BlockedIpCrudService(blockRows);
    final AnomalyRecordCrudService anomalyCrud = new AnomalyRecordCrudService(anomalyRows);
    final AppUserCrudService userCrud = new AppUserCrudService(userRows);
    final ProcessedRequestCrudService processedCrud = new ProcessedRequestCrudService(processedRows);

    final EngineSyncService engine = new EngineSyncService(ruleCrud, blockCrud, engineGateway, clock);
    final RuleCache ruleCache = new RuleCache(ruleCrud, clock, java.time.Duration.ofSeconds(30));
    final RuleService rules = new RuleService(ruleCrud, audit, engine, ruleCache);
    final AnomalyService anomalies = new AnomalyService(anomalyCrud, audit);
    final BlocklistService blocklist =
            new BlocklistService(blockCrud, anomalyCrud, processedCrud, audit, engine, events, clock);
    final JwtTokenIssuer tokens = new JwtTokenIssuer(new NimbusJwtEncoder(new com.nimbusds.jose.jwk.source.ImmutableSecret<>(
            new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))), jwtProperties, clock);
    final AuthService auth = new AuthService(userCrud, passwords, tokens, audit);

    final ShieldModuleImpl shield = new ShieldModuleImpl(blocklist, anomalies, rules, auth, audit, engine,
            new UserService(userCrud, passwords, audit), new ChaosAuditService(processedCrud, audit, clock));
}
