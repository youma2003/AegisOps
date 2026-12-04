package io.aegisops.commander.service.impl;

/** Waits between two samples or two attempts. Tests use a pause that does not wait. */
@FunctionalInterface
interface Pause {

    void sleep(long millis);

    Pause REAL = millis -> {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting", e);
        }
    };

    Pause NONE = millis -> {
    };
}
