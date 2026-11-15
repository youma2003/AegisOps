package io.aegisops.telemetry;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Smoke test: the telemetry app's Spring context starts.
 * Catches wiring mistakes (missing bean, bad config) as soon as a new pyramid layer is added to the app.
 */
@SpringBootTest
class TelemetryApplicationTest {

	@Test
	void contextLoads() {
	}

}
