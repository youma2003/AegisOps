package io.aegisops.telemetry;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.proto.v1.InfraControlServiceGrpc;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.service.grpc.cli.GrpcTelemetryModule;
import io.aegisops.telemetry.service.grpc.cli.TelemetryGrpcClientAutoConfiguration;
import io.aegisops.telemetry.ws.grpc.TelemetryGrpcServer;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The whole telemetry app on a real PostgreSQL (Docker must be running): Spring starts, Flyway creates the 6 tables
 * and the demo fleet, Hibernate validates the entities, and the facade reads through every layer
 * (service-impl → dal-jpa → PostgreSQL), locally and through the gRPC server the way commander will call it.
 * No probe and no Kafka here: the probe sync is delayed, nothing is published.
 */
@SpringBootTest(properties = {
        "aegis.probe.sync-initial-delay-ms=600000",
        "aegis.grpc.port=0",                       // any free port: never clashes with a running telemetry-app
        "aegis.grpc.internal-token=test-token",
        "aegisops.security.jwt.secret=a-test-secret-that-is-at-least-32-bytes-long"})
@Testcontainers
class TelemetryApplicationTest {

    /** Same image as deploy/docker-compose.yml. */
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired TelemetryModule telemetry;
    @Autowired TelemetryGrpcServer grpcServer;

    @Test
    void demoFleetAndCatalogue_throughTheFacade() {
        assertThat(telemetry.listServers()).extracting(ServerView::serverKey)
                .containsExactlyInAnyOrder("lb-01", "web-01", "web-02", "db-01");
        assertThat(telemetry.getServer("web-01").neighbours()).containsExactly("db-01", "lb-01");
        assertThat(telemetry.listChaosScenarios())
                .anySatisfy(s -> {
                    assertThat(s.name()).isEqualTo("DDoS on web-01");
                    assertThat(s.targetServerKey()).isEqualTo("web-01");
                    assertThat(s.attackerIps()).containsExactly("203.0.113.7", "198.51.100.23");
                });
    }

    @Test
    void commandersView_overRealGrpc_sameAnswersAsLocally() {
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", grpcServer.port()).usePlaintext()
                .intercept(TelemetryGrpcClientAutoConfiguration.outgoingMetadata("test-token")).build();
        try {
            TelemetryModule remote = new GrpcTelemetryModule(InfraControlServiceGrpc.newBlockingStub(channel),
                    Duration.ofSeconds(5));

            assertThat(remote.listServers()).containsExactlyInAnyOrderElementsOf(telemetry.listServers());
            assertThat(remote.getServer("web-01")).isEqualTo(telemetry.getServer("web-01"));
            assertThatThrownBy(() -> remote.getServer("web-99"))
                    .isInstanceOfSatisfying(AegisException.class,
                            e -> assertThat(e.type()).isEqualTo(ErrorType.NOT_FOUND));
        } finally {
            channel.shutdownNow();
        }
    }

}
