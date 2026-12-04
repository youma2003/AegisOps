package io.aegisops.shield.engine;

import io.aegisops.shield.engine.detect.Detector;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Clock;
import java.time.Duration;

/** The plain-Java pieces, made CDI beans (one of each for the whole engine). */
@ApplicationScoped
public class EngineBeans {

    @Produces
    @ApplicationScoped
    Clock clock() {
        return Clock.systemUTC();
    }

    @Produces
    @ApplicationScoped
    Detector detector(@ConfigProperty(name = "aegisops.engine.alert-cooldown", defaultValue = "60s") Duration cooldown,
                      @ConfigProperty(name = "aegisops.engine.max-suspect-ips", defaultValue = "20") int maxSuspectIps) {
        return new Detector(cooldown, maxSuspectIps);
    }

    @Produces
    @ApplicationScoped
    EngineCounters counters(Clock clock) {
        return new EngineCounters(clock);
    }
}
