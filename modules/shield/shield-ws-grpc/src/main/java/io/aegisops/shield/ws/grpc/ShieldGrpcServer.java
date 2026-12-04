package io.aegisops.shield.ws.grpc;

import io.grpc.BindableService;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeUnit;

/**
 * The gRPC server of shield-app, started and stopped with the Spring context (port 9192 by default).
 * Plain text inside the platform's network, like every other internal call (TLS is the gateway's job);
 * callers prove they belong to the platform with {@code x-internal-token}.
 */
public class ShieldGrpcServer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ShieldGrpcServer.class);

    private final ShieldGrpcProperties properties;
    private final BindableService service;
    private volatile Server server;

    public ShieldGrpcServer(ShieldGrpcProperties properties, BindableService service) {
        this.properties = properties;
        this.service = service;
    }

    @Override
    public void start() {
        if (!properties.tokenRequired()) {
            log.warn("aegisops.shield.grpc.internal-token is empty: ShieldService accepts calls without "
                    + "x-internal-token. Set AEGIS_INTERNAL_TOKEN outside local runs.");
        }
        try {
            server = Grpc.newServerBuilderForPort(properties.port(), InsecureServerCredentials.create())
                    .addService(ServerInterceptors.intercept(service,
                            new CallContextInterceptor(properties.internalToken())))
                    .build()
                    .start();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot start the gRPC server on port " + properties.port(), e);
        }
        log.info("gRPC ShieldService listening on port {}", server.getPort());
    }

    /** Lets running calls finish for up to 5 seconds, then cuts the rest. */
    @Override
    public void stop() {
        Server running = server;
        if (running == null) {
            return;
        }
        running.shutdown();
        try {
            if (!running.awaitTermination(5, TimeUnit.SECONDS)) {
                running.shutdownNow();
            }
        } catch (InterruptedException e) {
            running.shutdownNow();
            Thread.currentThread().interrupt();
        }
        server = null;
    }

    @Override
    public boolean isRunning() {
        return server != null;
    }

    /** The real port, useful when the configured port is 0. */
    public int port() {
        Server running = server;
        if (running == null) {
            throw new IllegalStateException("the gRPC server is not running");
        }
        return running.getPort();
    }
}
