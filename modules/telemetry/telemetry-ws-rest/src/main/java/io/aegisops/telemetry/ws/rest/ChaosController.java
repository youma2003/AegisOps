package io.aegisops.telemetry.ws.rest;

import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Chaos catalogue and starting a run. Stopping is per server: POST /api/v1/servers/{key}/chaos/stop. */
@RestController
@RequestMapping("/api/v1/chaos")
public class ChaosController {

    private final TelemetryModule telemetry;

    public ChaosController(TelemetryModule telemetry) {
        this.telemetry = telemetry;
    }

    @GetMapping("/scenarios")
    public List<ChaosScenarioView> scenarios() {
        return telemetry.listChaosScenarios();
    }

    /** {@code startedBy} is the authenticated caller (set by {@link ApiKeyAuthFilter}), never taken from the body. */
    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.CREATED)
    public ChaosRunView start(@RequestBody StartChaosRequest body,
                              @RequestAttribute(ApiKeyAuthFilter.CALLER) String caller) {
        return telemetry.startChaos(new StartChaosCommand(body.scenarioName(), caller));
    }

    public record StartChaosRequest(String scenarioName) {
    }
}
