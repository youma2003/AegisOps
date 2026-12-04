package io.aegisops.shield;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Launcher for the shield app (assembly layer).
 * Sits in the root package {@code io.aegisops.shield} so component scanning
 * finds every shield pyramid layer below it (ws.*, service.*, dal.*) and the app's own jobs (app.*).
 */
@SpringBootApplication
@EnableScheduling
public class ShieldApplication {

	public static void main(String[] args) {
		SpringApplication.run(ShieldApplication.class, args);
	}

}
