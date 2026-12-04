package io.aegisops.telemetry;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Launcher for the telemetry app (assembly layer).
 * Sits in the root package {@code io.aegisops.telemetry} so component scanning
 * finds every telemetry pyramid layer below it (ws.*, service.*, dal.*).
 * Scheduling: FleetSyncService re-registers the fleet on the Go probe every 30 s.
 */
@SpringBootApplication
@EnableScheduling
public class TelemetryApplication {

	public static void main(String[] args) {
		SpringApplication.run(TelemetryApplication.class, args);
	}

}
