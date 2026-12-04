package io.aegisops.shield.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Blocklist;
import io.aegisops.proto.v1.Empty;
import io.aegisops.proto.v1.EngineStats;
import io.aegisops.proto.v1.RuleSet;
import io.aegisops.proto.v1.Severity;
import io.aegisops.proto.v1.ShieldEngineServiceGrpc;
import io.aegisops.proto.v1.ShieldEngineServiceGrpc.ShieldEngineServiceBlockingStub;
import io.aegisops.proto.v1.ThresholdRule;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import io.smallrye.reactive.messaging.memory.InMemoryConnector;
import io.smallrye.reactive.messaging.memory.InMemorySink;
import jakarta.enterprise.inject.Any;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The whole engine: rules pushed over real gRPC (the way shield-app's plain grpc-java client does it, h2c on the
 * HTTP port), telemetry in and alerts out through in-memory channels.
 */
@QuarkusTest
@QuarkusTestResource(InMemoryKafka.class)
class ShieldEngineTest {

    private static final String TOKEN = "engine-token-for-tests";

    @Inject
    @Any
    InMemoryConnector kafka;

    private final ObjectMapper json = new ObjectMapper();
    private ManagedChannel channel;

    @BeforeEach
    void connect() {
        channel = ManagedChannelBuilder.forAddress("localhost", 18083).usePlaintext().build();
        kafka.sink("alerts-critical").clear();
    }

    @AfterEach
    void disconnect() throws InterruptedException {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void ddosFromTheProbe_becomesACriticalAlert_onceTheAttackersAreKnown() throws Exception {
        long version = System.nanoTime();
        ActionResult rules = engine(TOKEN).syncRules(RuleSet.newBuilder().setVersion(version)
                .addRules(ThresholdRule.newBuilder().setRuleId("r-rps-ip").setMetric("rps_per_ip").setOperator("GT")
                        .setValue(500).setWindowS(5).setSeverity(Severity.CRITICAL).setAnomalyType("DDOS"))
                .build());
        assertThat(rules.getSuccess()).isTrue();
        assertThat(engine(TOKEN).syncBlocklist(Blocklist.newBuilder().setVersion(version).addIps("203.0.113.9").build())
                .getSuccess()).isTrue();

        Instant start = Instant.parse("2026-11-09T14:03:00Z");
        for (int s = 0; s < 6; s++) {
            kafka.source("telemetry-traffic").send(traffic("ddos-01", start.plusSeconds(s)));
        }

        InMemorySink<String> alerts = kafka.sink("alerts-critical");
        await(() -> alerts.received().size() == 1);
        Message<String> alert = alerts.received().getFirst();
        JsonNode event = json.readTree(alert.getPayload());
        assertThat(event.path("eventType").asText()).isEqualTo("CriticalAnomalyDetectedEvent");
        assertThat(event.path("source").asText()).isEqualTo("shield-engine");
        assertThat(event.path("traceId").asText()).isEqualTo("a1b2c3d4e5f6");
        JsonNode p = event.path("payload");
        assertThat(p.path("serverId").asText()).isEqualTo("ddos-01");
        assertThat(p.path("anomalyType").asText()).isEqualTo("DDOS");
        assertThat(p.path("ruleId").asText()).isEqualTo("r-rps-ip");
        assertThat(p.path("observedValue").asDouble()).isEqualTo(812);
        assertThat(p.path("windowSeconds").asInt()).isEqualTo(5);
        assertThat(p.path("suspectIps").toString()).isEqualTo("[\"203.0.113.7\"]"); // .9 is already blocked
        @SuppressWarnings("unchecked")
        OutgoingKafkaRecordMetadata<String> meta = alert.getMetadata(OutgoingKafkaRecordMetadata.class).orElseThrow();
        assertThat(meta.getKey()).isEqualTo("ddos-01");
        assertThat(new String(meta.getHeaders().lastHeader("x-trace-id").value())).isEqualTo("a1b2c3d4e5f6");

        EngineStats stats = engine(TOKEN).getEngineStats(Empty.getDefaultInstance());
        assertThat(stats.getRulesVersion()).isEqualTo(version);
        assertThat(stats.getAlertsLastHour()).isPositive();
    }

    @Test
    void aSetWithABadRule_isRefusedAsAWhole() {
        ActionResult result = engine(TOKEN).syncRules(RuleSet.newBuilder().setVersion(Long.MAX_VALUE - 1)
                .addRules(ThresholdRule.newBuilder().setRuleId("r-bad").setMetric("bogus").setOperator("GT")
                        .setValue(1).setWindowS(5).setSeverity(Severity.HIGH).setAnomalyType("DDOS"))
                .build());

        assertThat(result.getSuccess()).isFalse();
        assertThat(result.getMessage()).contains("r-bad", "bogus");
        assertThat(engine(TOKEN).getEngineStats(Empty.getDefaultInstance()).getRulesVersion())
                .isNotEqualTo(Long.MAX_VALUE - 1);
    }

    @Test
    void callsWithoutTheInternalToken_areRefused() {
        for (String token : new String[]{null, "wrong"}) {
            assertThatThrownBy(() -> engine(token).getEngineStats(Empty.getDefaultInstance()))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
        }
    }

    @Test
    void aBrokenMessage_doesNotStopTheStream() {
        kafka.source("telemetry-metrics").send("{not json");
        kafka.source("telemetry-traffic").send(traffic("other-01", Instant.parse("2026-11-09T15:00:00Z")));
        // no exception escapes, the next message is still processed (no rule matches it, so no alert)
        assertThat(kafka.sink("alerts-critical").received()).isEmpty();
    }

    private ShieldEngineServiceBlockingStub engine(String token) {
        Metadata md = new Metadata();
        if (token != null) {
            md.put(Metadata.Key.of("x-internal-token", Metadata.ASCII_STRING_MARSHALLER), token);
        }
        return ShieldEngineServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(md));
    }

    private static String traffic(String serverId, Instant windowStart) {
        return """
                {"eventId":"6f1c2e7a-0000-4000-8000-000000000002","eventType":"TrafficSampleEvent","version":1,
                 "occurredAt":"%s","traceId":"a1b2c3d4e5f6","source":"aegis-probe",
                 "payload":{"serverId":"%s","windowStart":"%s","windowSeconds":1,
                   "bySourceIp":[{"ip":"203.0.113.7","requests":812},{"ip":"203.0.113.9","requests":900},
                                 {"ip":"10.0.0.15","requests":4}]}}
                """.formatted(windowStart.plusSeconds(1), serverId, windowStart);
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not met within 10 s");
            }
            Thread.sleep(50);
        }
    }
}
