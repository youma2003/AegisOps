package io.aegisops.shield.dal.messaging;

/** An event could not be handed to Kafka. The caller logs it: the database change it describes is already committed. */
public class EventPublishException extends RuntimeException {

    public EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
