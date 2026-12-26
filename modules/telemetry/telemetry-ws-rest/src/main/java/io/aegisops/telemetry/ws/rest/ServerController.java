package io.aegisops.telemetry.ws.rest;

import io.aegisops.core.infra.Checks;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.MetricSample;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * Servers: read, live metrics, manual remediation (the dashboard's buttons; commander uses gRPC instead), stop chaos.
 * Only translates HTTP to facade calls.
 */
@RestController
@RequestMapping("/api/v1/servers")
@PreAuthorize("hasRole('VIEWER')")              // reading: VIEWER, SRE and ADMIN (role hierarchy of core-ws)
public class ServerController {

    /** Same header name as most public APIs; commander's gRPC carries the key in the message instead. */
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final TelemetryModule telemetry;

    public ServerController(TelemetryModule telemetry) {
        this.telemetry = telemetry;
    }

    @GetMapping
    public List<ServerView> list() {
        return telemetry.listServers();
    }

    @GetMapping("/{serverKey}")
    public ServerView get(@PathVariable("serverKey") String serverKey) {
        return telemetry.getServer(serverKey);
    }

    @GetMapping("/{serverKey}/metrics")
    public MetricSample metrics(@PathVariable("serverKey") String serverKey) {
        return telemetry.getLiveMetrics(serverKey);
    }

    @PostMapping("/{serverKey}/isolate")
    @PreAuthorize("hasRole('SRE')")
    public ActionOutcome isolate(@PathVariable("serverKey") String serverKey, @RequestBody RemediationRequest body,
                                 @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        return remediate(serverKey, body, idempotencyKey, telemetry::isolateServer);
    }

    @PostMapping("/{serverKey}/reintegrate")
    @PreAuthorize("hasRole('SRE')")
    public ActionOutcome reintegrate(@PathVariable("serverKey") String serverKey, @RequestBody RemediationRequest body,
                                     @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        return remediate(serverKey, body, idempotencyKey, telemetry::reintegrateServer);
    }

    @PostMapping("/{serverKey}/restart")
    @PreAuthorize("hasRole('SRE')")
    public ActionOutcome restart(@PathVariable("serverKey") String serverKey, @RequestBody RemediationRequest body,
                                 @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        return remediate(serverKey, body, idempotencyKey, telemetry::restartServer);
    }

    /** ADMIN only, like starting one. Idempotent by nature: nothing running is a success. */
    @PostMapping("/{serverKey}/chaos/stop")
    @PreAuthorize("hasRole('ADMIN')")
    public ActionOutcome stopChaos(@PathVariable("serverKey") String serverKey) {
        return telemetry.stopChaos(serverKey);
    }

    private static ActionOutcome remediate(String serverKey, RemediationRequest body, String idempotencyKey,
                                           Function<RemediationCommand, ActionOutcome> action) {
        Checks.notBlank(idempotencyKey, "Header " + IDEMPOTENCY_KEY);          // 400, core-ws has no rule for a missing header
        return action.apply(new RemediationCommand(serverKey, body.incidentId(), body.reason(), idempotencyKey));
    }

    /** Body of isolate / reintegrate / restart. Checked when the command is built (400 if blank or missing). */
    public record RemediationRequest(UUID incidentId, String reason) {
    }
}
