package io.aegisops.telemetry.ws.rest;

import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Chaos catalogue and starting a run. Stopping is per server: POST /api/v1/servers/{key}/chaos/stop. */
@RestController
@RequestMapping("/api/v1/chaos")
@PreAuthorize("hasRole('VIEWER')")              // reading: VIEWER, SRE and ADMIN (role hierarchy of core-ws)
public class ChaosController {

    private final TelemetryModule telemetry;

    public ChaosController(TelemetryModule telemetry) {
        this.telemetry = telemetry;
    }

    @GetMapping("/scenarios")
    public List<ChaosScenarioView> scenarios() {
        return telemetry.listChaosScenarios();
    }

    /** ADMIN only. {@code startedBy} is the token's user, never taken from the body. */
    @PostMapping("/runs")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public ChaosRunView start(@RequestBody StartChaosRequest body, Authentication caller) {
        return telemetry.startChaos(new StartChaosCommand(body.scenarioName(), caller.getName()));
    }

    public record StartChaosRequest(String scenarioName) {
    }
}
