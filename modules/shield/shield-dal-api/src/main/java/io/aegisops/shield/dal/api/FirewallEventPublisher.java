package io.aegisops.shield.dal.api;

import io.aegisops.shield.infra.event.FirewallPayload;

/**
 * Publishes the firewall commands on Kafka topic aegis.firewall.commands (events/schemas/firewall-command.schema.json),
 * read by the probe and the engine. Implemented by shield-dal-messaging, which wraps the payload in an EventEnvelope.
 */
public interface FirewallEventPublisher {

    /** IpBlockedEvent. */
    void ipBlocked(FirewallPayload payload, String traceId);

    /** IpUnblockedEvent. */
    void ipUnblocked(FirewallPayload payload, String traceId);
}
