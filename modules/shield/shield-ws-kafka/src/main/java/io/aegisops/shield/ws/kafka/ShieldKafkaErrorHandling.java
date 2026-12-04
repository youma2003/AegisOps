package io.aegisops.shield.ws.kafka;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.event.Topics;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * The contract's error rule (docs/conventions.md), same as commander's: a message that fails 3 times goes to
 * {@code <topic>.dlq} (same partition) instead of blocking the topic. A message that breaks the contract
 * (AegisException: bad JSON, missing field...) will never succeed, so it goes to the .dlq at once.
 * A database that is briefly down is retried. Spring Boot applies this handler to every listener of the app.
 */
@Configuration(proxyBeanMethods = false)
public class ShieldKafkaErrorHandling {

    @Bean
    public DefaultErrorHandler shieldKafkaErrorHandler(KafkaTemplate<?, ?> template) {
        DeadLetterPublishingRecoverer toDlq = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> new TopicPartition(Topics.dlq(record.topic()), record.partition()));
        DefaultErrorHandler handler = new DefaultErrorHandler(toDlq, new FixedBackOff(500L, 2L)); // 1 try + 2 retries
        handler.addNotRetryableExceptions(AegisException.class);
        return handler;
    }
}
