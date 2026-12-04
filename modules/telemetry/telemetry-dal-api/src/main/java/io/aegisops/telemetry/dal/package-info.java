/**
 * TIER 3 (Data) of the telemetry pyramid (owner: M1): interfaces only, no implementation.
 *
 * <p>Plain Java, no Spring, no JPA, no gRPC, no Kafka.
 * <ul>
 *   <li>Repositories (database): implemented by telemetry-dal-jpa. Each one is owned by exactly one CRUD service
 *       in telemetry-service-impl; nothing else calls it.</li>
 *   <li>{@link io.aegisops.telemetry.dal.ProbeGateway} (Go probe, gRPC): implemented by telemetry-dal-grpc.</li>
 *   <li>{@link io.aegisops.telemetry.dal.TelemetryEventPublisher} (Kafka): implemented by telemetry-dal-messaging.</li>
 * </ul>
 * The gateway and the publisher hold no table, so they have no CRUD service: the business services call them.
 */
package io.aegisops.telemetry.dal;
