package io.aegisops.shield.app;

import io.aegisops.shield.service.impl.BlocklistService;
import io.aegisops.shield.service.impl.EngineSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The app's timers: when to run what the services already know how to do. No business logic here.
 * <ul>
 *   <li>on startup, then every {@code aegisops.shield.jobs.resync-every}: send rules and blocklist to the engine,
 *       so an engine that restarted or missed a push catches up;</li>
 *   <li>every {@code aegisops.shield.jobs.purge-expired-every}: delete expired blocks (and push the new blocklist).</li>
 * </ul>
 */
@Component
public class ShieldJobs {

    private static final Logger log = LoggerFactory.getLogger(ShieldJobs.class);

    private final BlocklistService blocklist;
    private final EngineSyncService engine;

    public ShieldJobs(BlocklistService blocklist, EngineSyncService engine) {
        this.blocklist = blocklist;
        this.engine = engine;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void syncEngineOnStartup() {
        engine.resyncAll();
    }

    @Scheduled(initialDelayString = "${aegisops.shield.jobs.resync-every}",
            fixedDelayString = "${aegisops.shield.jobs.resync-every}")
    public void resyncEngine() {
        engine.resyncAll();
    }

    @Scheduled(fixedDelayString = "${aegisops.shield.jobs.purge-expired-every}")
    public void purgeExpiredBlocks() {
        try {
            int deleted = blocklist.purgeExpired();
            if (deleted > 0) {
                log.info("Removed {} expired IP block(s)", deleted);
            }
        } catch (RuntimeException e) {
            // A failed run must not stop the timer: the next run tries again.
            log.warn("Purging expired blocks failed: {}", e.toString());
        }
    }
}
