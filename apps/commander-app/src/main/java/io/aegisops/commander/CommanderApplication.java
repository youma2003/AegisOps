package io.aegisops.commander;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Launcher for the commander app (assembly layer).
 * Sits in the root package {@code io.aegisops.commander} so component scanning
 * finds every commander pyramid layer below it (ws.*, service.*, dal.*).
 */
@SpringBootApplication
public class CommanderApplication {

	public static void main(String[] args) {
		SpringApplication.run(CommanderApplication.class, args);
	}

}
