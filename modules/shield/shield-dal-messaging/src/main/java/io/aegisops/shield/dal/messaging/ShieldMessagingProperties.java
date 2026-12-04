package io.aegisops.shield.dal.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code aegisops.shield.kafka.*}. The broker address itself is Spring Boot's {@code spring.kafka.bootstrap-servers}.
 *
 * @param sendTimeout how long to wait for Kafka to acknowledge an event before reporting a failure
 */
@ConfigurationProperties("aegisops.shield.kafka")
public record ShieldMessagingProperties(@DefaultValue("5s") Duration sendTimeout) {
}
