package io.aegisops.telemetry.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data access to table {@code processed_request}. Internal to this module: only
 * {@link JpaProcessedRequestRepository} uses it. The idempotency key is the primary key, so findById is the lookup.
 */
interface ProcessedRequestJpaRepository extends JpaRepository<ProcessedRequestEntity, String> {
}
