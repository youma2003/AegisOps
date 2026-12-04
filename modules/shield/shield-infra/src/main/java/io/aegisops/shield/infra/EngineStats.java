package io.aegisops.shield.infra;

/**
 * What the Quarkus engine reports about itself (GetEngineStats in shield_engine.proto).
 *
 * @param eventsPerSec   metric events it processes per second right now
 * @param alertsLastHour anomalies it raised in the last hour
 * @param rulesVersion   version of the rule set it is applying (compare with shield's latest sync)
 */
public record EngineStats(long eventsPerSec, long alertsLastHour, long rulesVersion) {
}
