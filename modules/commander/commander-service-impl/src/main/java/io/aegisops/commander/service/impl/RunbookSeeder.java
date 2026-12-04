package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Runbook;
import io.aegisops.core.infra.error.ConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Loads the built-in runbooks (classpath {@code runbooks/RB-xx.md}) into the runbook table when the app starts.
 * A runbook already stored is left untouched, so edits made through the API are kept and a restart adds nothing twice.
 * File name = code (RB-01), first "# " line = title, whole file = content.
 */
@Component
class RunbookSeeder {

    private static final Logger log = LoggerFactory.getLogger(RunbookSeeder.class);
    static final String LOCATION = "classpath*:runbooks/RB-*.md";

    private final RunbookCrudService runbooks;

    RunbookSeeder(RunbookCrudService runbooks) {
        this.runbooks = runbooks;
    }

    @EventListener(ContextRefreshedEvent.class)
    void onStartup() {
        seed();
    }

    /** @return how many runbooks were added */
    int seed() {
        int added = 0;
        try {
            for (Resource file : new PathMatchingResourcePatternResolver().getResources(LOCATION)) {
                String code = file.getFilename().replace(".md", "");
                if (runbooks.exists(code)) {
                    continue;
                }
                String content = file.getContentAsString(StandardCharsets.UTF_8);
                try {
                    runbooks.create(new Runbook(UUID.randomUUID(), code, title(content, code), content));
                    added++;
                } catch (ConflictException anotherInstanceWasFaster) {
                    // two instances starting at the same time: the other one stored it
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the built-in runbooks", e);
        }
        if (added > 0) {
            log.info("Loaded {} built-in runbook(s)", added);
        }
        return added;
    }

    private static String title(String content, String code) {
        return content.lines()
                .filter(line -> line.startsWith("# "))
                .map(line -> line.substring(2).trim())
                .findFirst()
                .orElse(code);
    }
}
