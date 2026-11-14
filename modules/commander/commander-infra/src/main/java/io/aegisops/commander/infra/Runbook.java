package io.aegisops.commander.infra;

import io.aegisops.core.infra.Checks;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A runbook the AI can follow (table runbook; its chunks and embeddings live in runbook_chunk, in the DAL).
 *
 * @param code readable id used by the AI and the events, e.g. {@code RB-01}
 */
public record Runbook(UUID id, String code, String title, String content) {

    private static final Pattern CODE = Pattern.compile("RB-\\d{2,}");

    public Runbook {
        Checks.notNull(id, "id");
        Checks.isTrue(code != null && CODE.matcher(code).matches(), "code must look like RB-01, was " + code);
        Checks.notBlank(title, "title");
        Checks.notBlank(content, "content");
    }
}
