package io.aegisops.telemetry.infra;

/** A remediation action that commander can ask telemetry for (table processed_request). Same names as infra_control.proto. */
public enum RemediationOperation {
    /** IsolateServer: the server stops receiving traffic. */
    ISOLATE,
    /** ReintegrateServer: an isolated server comes back. */
    REINTEGRATE,
    /** RestartServer: DOWN then UP. */
    RESTART
}
