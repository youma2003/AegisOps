/**
 * Facade of the commander pyramid (owner: M3): the only way into the module.
 *
 * <p>Interfaces only, built on the records of commander-infra. The ws-* layers (REST, Kafka, gRPC) and the
 * other modules depend on this package, never on commander-service-impl. A contract: any change needs a PR
 * approved by all three members.
 */
package io.aegisops.commander.service.api;
