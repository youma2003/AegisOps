package io.aegisops.core.infra;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.error.Problem;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.core.infra.event.EventEnvelope;
import io.aegisops.core.infra.event.EventTypes;
import io.aegisops.core.infra.event.Sources;
import io.aegisops.core.infra.event.Topics;
import io.aegisops.core.infra.trace.TraceIds;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreInfraTest {

    @Test
    void severityOrder() {
        assertTrue(Severity.CRITICAL.isAtLeast(Severity.HIGH));
        assertTrue(Severity.HIGH.isAtLeast(Severity.HIGH));
        assertFalse(Severity.LOW.isAtLeast(Severity.MEDIUM));
    }

    @Test
    void problemFollowsTheContractFormat() {
        ErrorType chaosRunning = new ErrorType("chaos-already-running", "Chaos already running", 409);
        Problem p = Problem.of(new ConflictException(chaosRunning, "Server web-01 already has chaos c-91"), "a1b2c3d4e5f6");

        assertEquals(URI.create("https://aegisops.io/errors/chaos-already-running"), p.type());
        assertEquals("Chaos already running", p.title());
        assertEquals(409, p.status());
        assertEquals("Server web-01 already has chaos c-91", p.detail());
        assertEquals("a1b2c3d4e5f6", p.traceId());
    }

    @Test
    void notFound() {
        NotFoundException e = new NotFoundException("Server", "web-01");
        assertEquals("Server web-01 not found", e.detail());
        assertEquals(404, e.type().httpStatus());
    }

    @Test
    void conflictNeeds409() {
        assertThrows(IllegalArgumentException.class, () -> new ConflictException(ErrorType.NOT_FOUND, "x"));
    }

    @Test
    void traceIds() {
        String id = TraceIds.newTraceId();
        assertEquals(12, id.length());
        assertTrue(TraceIds.isValid(id));
        assertEquals("a1b2c3d4e5f6", TraceIds.reuseOrCreate("a1b2c3d4e5f6"));
        assertFalse(TraceIds.isValid("<script>"));
        assertTrue(TraceIds.isValid(TraceIds.reuseOrCreate("<script>")));
        assertTrue(TraceIds.isValid(TraceIds.reuseOrCreate(null)));
    }

    @Test
    void envelopeChecksTypeAndSource() {
        EventEnvelope<String> e = EventEnvelope.of(EventTypes.CHAOS_INJECTED, Sources.TELEMETRY, "a1b2c3d4e5f6", "payload");
        assertEquals(1, e.version());

        assertThrows(ValidationException.class,
                () -> EventEnvelope.of("UnknownEvent", Sources.TELEMETRY, "a1b2c3d4e5f6", "payload"));
        assertThrows(ValidationException.class,
                () -> EventEnvelope.of(EventTypes.CHAOS_INJECTED, "someone", "a1b2c3d4e5f6", "payload"));
    }

    @Test
    void dlqTopic() {
        assertEquals("aegis.alerts.critical.dlq", Topics.dlq(Topics.ALERTS_CRITICAL));
    }

    @Test
    void ipAddresses() {
        assertTrue(IpAddresses.isValid("203.0.113.7"));
        assertTrue(IpAddresses.isValid("2001:db8::1"));
        assertTrue(IpAddresses.isValid("::ffff:192.0.2.1"));
        assertFalse(IpAddresses.isValid("999.1.1.1"));
        assertFalse(IpAddresses.isValid("01.2.3.4"));
        assertFalse(IpAddresses.isValid(":::::"));
        assertFalse(IpAddresses.isValid("1:2"));
        assertFalse(IpAddresses.isValid("fe80::1%eth0"));
        assertFalse(IpAddresses.isValid("example.com"));
        assertFalse(IpAddresses.isValid(null));
    }

    @Test
    void nullElementsAre400NotNpe() {
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThrows(ValidationException.class, () -> Checks.listOf(withNull, "ips"));
        assertThrows(ValidationException.class, () -> Checks.ipList(List.of("203.0.113.7", "nope"), "ips"));
        assertEquals(List.of(), Checks.listOf(null, "ips"));
    }

    @Test
    void checks() {
        assertThrows(ValidationException.class, () -> Checks.inRange(1.5, 0, 1, "intensity"));
        assertThrows(ValidationException.class, () -> Checks.inRange(Double.NaN, 0, 1, "intensity"));
        assertThrows(ValidationException.class, () -> Checks.notBlank(" ", "name"));
        assertEquals(0.5, Checks.inRange(0.5, 0, 1, "intensity"));
    }
}
