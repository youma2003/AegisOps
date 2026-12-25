package io.aegisops.commander.dal.messaging;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers {@link CommanderMessagingProperties}; picked up by commander-app's component scan (package io.aegisops.commander). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CommanderMessagingProperties.class)
public class CommanderMessagingConfiguration {
}
