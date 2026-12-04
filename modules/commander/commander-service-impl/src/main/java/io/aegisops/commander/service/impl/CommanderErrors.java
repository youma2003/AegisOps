package io.aegisops.commander.service.impl;

import io.aegisops.core.infra.error.ErrorType;

/** The 409 error types of the commander module (rendered as problem+json by the WS layer). */
final class CommanderErrors {

    /** approve / reject on an incident that is not waiting for a human. */
    static final ErrorType NOT_AWAITING_APPROVAL =
            new ErrorType("incident-not-awaiting-approval", "Incident is not awaiting approval", 409);

    /** createRunbook with a code (RB-01...) that another runbook already uses. */
    static final ErrorType RUNBOOK_CODE_TAKEN =
            new ErrorType("runbook-code-taken", "Runbook code already used", 409);

    private CommanderErrors() {
    }
}
