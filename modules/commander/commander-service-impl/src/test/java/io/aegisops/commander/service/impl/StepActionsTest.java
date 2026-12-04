package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StepActionsTest {

    private final FakeServices.Calls calls = new FakeServices.Calls();
    private final FakeServices.FakeShield shield = new FakeServices.FakeShield(calls);
    private final FakeServices.FakeTelemetry telemetry = new FakeServices.FakeTelemetry(calls);
    private final StepActions actions = new StepActions(shield, telemetry);

    private final Incident ddos = Incident.open("an-1", "web-01", AnomalyType.DDOS, Severity.CRITICAL,
            Instant.parse("2026-11-09T14:03:12Z"));

    @Test
    void blockIp_goesToShield_withTheServerTheIncidentTheTtlAndTheKey() {
        RemediationStep block = RemediationStep.planned(ddos.id(), 1, ActionType.BLOCK_IP, "203.0.113.7");

        actions.run(block, ddos);

        assertThat(calls.log).containsExactly("BLOCK_IP 203.0.113.7 key=" + block.idempotencyKey());
        assertThat(shield.lastServerId).isEqualTo("web-01");
        assertThat(shield.lastIncidentId).isEqualTo(ddos.id().toString());
        assertThat(shield.lastTtlMinutes).isEqualTo(60);
    }

    @Test
    void compensatingABlock_unblocks_withItsOwnKey() {
        RemediationStep block = RemediationStep.planned(ddos.id(), 1, ActionType.BLOCK_IP, "203.0.113.7");

        actions.compensate(block, ddos);

        assertThat(calls.log).containsExactly("UNBLOCK_IP 203.0.113.7 key=" + block.idempotencyKey() + "-undo");
    }

    @Test
    void serverActions_goToTelemetry_withARemediationCommand() {
        RemediationStep isolate = RemediationStep.planned(ddos.id(), 1, ActionType.ISOLATE, "db-01");
        RemediationStep restart = RemediationStep.planned(ddos.id(), 2, ActionType.RESTART, "db-01");
        RemediationStep stop = RemediationStep.planned(ddos.id(), 3, ActionType.STOP_CHAOS, "db-01");
        RemediationStep reintegrate = RemediationStep.planned(ddos.id(), 4, ActionType.REINTEGRATE, "db-01");

        actions.run(isolate, ddos);
        actions.run(restart, ddos);
        actions.run(stop, ddos);
        actions.run(reintegrate, ddos);
        actions.compensate(isolate, ddos);   // ISOLATE is undone by REINTEGRATE

        assertThat(calls.log).containsExactly(
                "ISOLATE db-01 key=" + isolate.idempotencyKey(),
                "RESTART db-01 key=" + restart.idempotencyKey(),
                "STOP_CHAOS db-01",
                "REINTEGRATE db-01 key=" + reintegrate.idempotencyKey(),
                "REINTEGRATE db-01 key=" + isolate.idempotencyKey() + "-undo");
        assertThat(telemetry.lastCommand.incidentId()).isEqualTo(ddos.id());
        assertThat(telemetry.lastCommand.reason()).contains("DDOS on web-01");
    }

    @Test
    void telemetrySaysFailure_isAStepFailure() {
        telemetry.failingActions.add("RESTART");
        RemediationStep restart = RemediationStep.planned(ddos.id(), 1, ActionType.RESTART, "web-01");

        assertThatThrownBy(() -> actions.run(restart, ddos))
                .isInstanceOf(StepFailedException.class)
                .hasMessageContaining("RESTART failed on web-01");
    }

    @Test
    void verify_isNotAnAction() {
        RemediationStep verify = RemediationStep.planned(ddos.id(), 1, ActionType.VERIFY, "web-01");

        assertThatThrownBy(() -> actions.run(verify, ddos)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withoutOneOfTheFacades_theSagaIsOff() {
        assertThat(actions.available()).isTrue();
        assertThat(new StepActions(null, telemetry).available()).isFalse();
        assertThat(new StepActions(shield, null).available()).isFalse();
    }
}
