/**
 * Tier 3 (Data) of the commander pyramid, contract side (owner: M3): one repository interface per table of
 * commander_db.
 *
 * <p>Plain Java, built on the records of commander-infra. Implemented by commander-dal-jpa, used only by
 * commander-service-impl: each repository is owned by exactly one CRUD service.
 */
package io.aegisops.commander.dal;
