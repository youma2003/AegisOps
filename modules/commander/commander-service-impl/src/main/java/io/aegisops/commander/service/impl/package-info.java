/**
 * Tier 2 (Business) of the commander pyramid (owner: M3).
 *
 * <ul>
 *   <li>CRUD services: one per repository of commander-dal-api, and the only class that uses it
 *       ({@code IncidentCrudService}, {@code RemediationStepCrudService}, {@code AiDecisionCrudService},
 *       {@code PostmortemCrudService}, {@code RunbookCrudService}).</li>
 *   <li>Business services: rules that span more than one read or write ({@code IncidentLifecycleService}).
 *       They call CRUD services, never repositories.</li>
 *   <li>{@code CommanderModuleImpl}: the implementation of the facade {@code CommanderModule}.</li>
 * </ul>
 *
 * <p>Every class is package-private: the rest of the system only sees the facade interface.
 */
package io.aegisops.commander.service.impl;
