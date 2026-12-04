package io.aegisops.shield.ws.rest;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/blocklist} (a manual block from the dashboard):
 * <pre>
 * {"ip":"203.0.113.7","serverId":"web-01","reason":"Scanning /admin","ttlMinutes":60}
 * </pre>
 *
 * @param serverId   optional: absent = every server
 * @param ttlMinutes optional: absent or 0 = permanent; at most 30 days
 */
public record BlockRequest(
        @NotBlank @Size(max = 45) String ip,
        @Size(max = 64) String serverId,
        @NotBlank @Size(max = 500) String reason,
        @Min(0) @Max(43_200) Integer ttlMinutes) {

    int ttlOrPermanent() {
        return ttlMinutes == null ? 0 : ttlMinutes;
    }

    String serverIdOrAll() {
        return serverId == null || serverId.isBlank() ? null : serverId;
    }
}
