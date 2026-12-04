package io.aegisops.shield.dal.messaging;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers {@link ShieldMessagingProperties}; picked up by shield-app's component scan (package io.aegisops.shield). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ShieldMessagingProperties.class)
public class ShieldMessagingConfiguration {
}
