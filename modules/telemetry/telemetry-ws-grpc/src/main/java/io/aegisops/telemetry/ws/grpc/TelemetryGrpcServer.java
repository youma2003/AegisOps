package io.aegisops.telemetry.ws.grpc;

import io.aegisops.telemetry.api.TelemetryModule;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeUnit;

/**
 * Runs the gRPC server inside telemetry-app, started and stopped with the Spring context.
 * <pre>
 * aegis.grpc.port            default 9191 (conventions.md)
 * aegis.grpc.internal-token  shared secret between our services (x-internal-token); blank = every call refused
 * </pre>
 */
@Component
public class TelemetryGrpcServer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TelemetryGrpcServer.class);

    private final TelemetryModule telemetry;
    private final int port;
    private final String internalToken;
    private volatile Server server;

    public TelemetryGrpcServer(TelemetryModule telemetry,
                               @Value("${aegis.grpc.port:9191}") int port,
                               @Value("${aegis.grpc.internal-token:}") String internalToken) {
        this.telemetry = telemetry;
        this.port = port;
        this.internalToken = internalToken;
    }

    @Override
    public void start() {
        if (internalToken.isBlank()) {
            log.warn("No aegis.grpc.internal-token configured: every InfraControlService call will be refused");
        }
        try {
            // Interceptors run last-added-first: trace id is set before the token check logs anything.
            server = Grpc.newServerBuilderForPort(port, InsecureServerCredentials.create())
                    .addService(ServerInterceptors.intercept(new InfraControlGrpcService(telemetry),
                            GrpcServerInterceptors.internalToken(internalToken), GrpcServerInterceptors.traceId()))
                    .build()
                    .start();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot start gRPC server on port " + port, e);
        }
        log.info("InfraControlService (gRPC) listening on {}", server.getPort());
    }

    @Override
    public void stop() {
        Server s = server;
        if (s != null) {
            s.shutdown();
            try {
                if (!s.awaitTermination(5, TimeUnit.SECONDS)) {
                    s.shutdownNow();
                }
            } catch (InterruptedException e) {
                s.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        Server s = server;
        return s != null && !s.isShutdown();
    }

    /** The port really used (useful when configured as 0 in tests). */
    public int port() {
        return server.getPort();
    }
}
