package io.aegisops.commander.llm.api;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.core.infra.Checks;

import java.util.List;

/**
 * What a planner gets: the incident, the suspect IPs of the alert (the targets of BLOCK_IP), and the runbooks it may
 * choose from.
 */
public record PlanRequest(Incident incident, List<String> suspectIps, List<Runbook> runbooks) {

    public PlanRequest {
        Checks.notNull(incident, "incident");
        suspectIps = Checks.ipList(suspectIps, "suspectIps");
        runbooks = Checks.listOf(runbooks, "runbooks");
    }
}
