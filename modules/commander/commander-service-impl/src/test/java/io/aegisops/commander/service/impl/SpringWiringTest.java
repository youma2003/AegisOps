package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.AiDecisionRepository;
import io.aegisops.commander.dal.IncidentRepository;
import io.aegisops.commander.dal.PostmortemRepository;
import io.aegisops.commander.dal.RemediationStepRepository;
import io.aegisops.commander.dal.RunbookRepository;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring can build the module: component scanning finds the services and CommanderModuleImpl, injects them
 * through their constructors, and hands out the facade by its interface. The repositories are the in-memory
 * fakes here; in the app they are the JPA adapters of commander-dal-jpa.
 */
@SpringJUnitConfig(SpringWiringTest.Wiring.class)
class SpringWiringTest {

    @Configuration
    @ComponentScan(basePackageClasses = CommanderModuleImpl.class)
    static class Wiring {
        @Bean IncidentRepository incidentRepository() { return new InMemoryRepositories.Incidents(); }
        @Bean RemediationStepRepository remediationStepRepository() { return new InMemoryRepositories.Steps(); }
        @Bean AiDecisionRepository aiDecisionRepository() { return new InMemoryRepositories.Decisions(); }
        @Bean PostmortemRepository postmortemRepository() { return new InMemoryRepositories.Postmortems(); }
        @Bean RunbookRepository runbookRepository() { return new InMemoryRepositories.Runbooks(); }
    }

    @Autowired
    CommanderModule commander;   // asked for by its interface, like ws-rest and ws-kafka will

    @Test
    void theFacadeIsWiredAndWorks() {
        Incident incident = commander.openIncident(new AnomalyAlert("an-wiring", "web-01", AnomalyType.DDOS,
                Severity.CRITICAL, Instant.parse("2026-11-09T14:03:12Z"), "rps_per_ip", 812, 500,
                List.of("203.0.113.7")));

        assertThat(commander).isInstanceOf(CommanderModuleImpl.class);
        assertThat(commander.getIncident(incident.id()).status()).isEqualTo(IncidentStatus.DETECTED);
    }
}
