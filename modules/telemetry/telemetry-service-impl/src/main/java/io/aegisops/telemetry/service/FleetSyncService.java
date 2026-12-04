package io.aegisops.telemetry.service;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.service.crud.ServerCrudService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Keeps the Go probe's fleet in line with telemetry_db: registers every server on the probe, shortly after start-up
 * and then every 30 s. The probe keeps its fleet in memory, so a probe restart is repaired at the next round;
 * RegisterServer is idempotent, so repeating it is harmless.
 *
 * <p>Needs {@code @EnableScheduling} in the app. A probe that is down is only logged: the next round retries.
 */
@Service
public class FleetSyncService {

    private static final Logger log = LoggerFactory.getLogger(FleetSyncService.class);

    private final ServerCrudService servers;
    private final ProbeGateway probe;

    public FleetSyncService(ServerCrudService servers, ProbeGateway probe) {
        this.servers = servers;
        this.probe = probe;
    }

    /** @return how many servers the probe accepted */
    @Scheduled(initialDelayString = "${aegis.probe.sync-initial-delay-ms:2000}",
            fixedDelayString = "${aegis.probe.sync-period-ms:30000}")
    public int registerFleetOnProbe() {
        int accepted = 0;
        for (Server server : servers.findAll()) {
            try {
                ProbeResult result = probe.registerServer(server);
                if (result.success()) {
                    accepted++;
                } else {
                    log.warn("Probe refused {}: {}", server.serverKey(), result.message());
                }
            } catch (AegisException e) {
                log.warn("Probe sync stopped, will retry: {}", e.detail());
                return accepted;
            }
        }
        log.debug("Probe fleet in sync: {} servers", accepted);
        return accepted;
    }
}
