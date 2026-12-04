package io.aegisops.commander.llm.api;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.core.infra.Checks;

/** One step of a proposed plan: an allowed action and what it applies to (an IP for BLOCK_IP, else a server key). */
public record PlannedStep(ActionType action, String target) {

    public PlannedStep {
        Checks.notNull(action, "action");
        Checks.notBlank(target, "target");
    }
}
