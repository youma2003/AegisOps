package io.aegisops.commander.service.impl;

/** Another service answered that an action did not succeed (e.g. telemetry could not isolate the server). */
class StepFailedException extends RuntimeException {

    StepFailedException(String message) {
        super(message);
    }
}
