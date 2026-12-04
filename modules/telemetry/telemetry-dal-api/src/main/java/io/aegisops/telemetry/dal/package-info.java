/**
 * TIER 3 (Data) of the telemetry pyramid (owner: M1): repository interfaces, no implementation.
 *
 * <p>Plain Java, no Spring, no JPA. Implemented by telemetry-dal-jpa. Each repository is owned by exactly
 * one CRUD service in telemetry-service-impl; nothing else calls it.
 */
package io.aegisops.telemetry.dal;
