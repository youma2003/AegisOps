package io.aegisops.telemetry.service;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.ProcessedRequest;
import io.aegisops.telemetry.infra.RemediationOperation;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.ServerStatusChange;
import io.aegisops.telemetry.infra.TopologyLink;
import io.aegisops.telemetry.service.crud.ProcessedRequestCrudService;
import io.aegisops.telemetry.service.crud.ServerCrudService;
import io.aegisops.telemetry.service.crud.ServerStatusHistoryCrudService;
import io.aegisops.telemetry.service.crud.TopologyLinkCrudService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Business service for servers: views with neighbours, live metrics, and the remediation actions commander asks for
 * (isolate, reintegrate, restart).
 *
 * <p>Calls CRUD services, never repositories, and the {@link ProbeGateway} for the Go probe.
 * A remediation runs in one transaction: idempotency check → probe → status change → history line → stored outcome.
 * A probe that cannot be reached throws (503) and nothing is stored, so commander can retry with the same key.
 */
@Service
@Transactional
public class ServerService {

    private final ServerCrudService servers;
    private final TopologyLinkCrudService links;
    private final ServerStatusHistoryCrudService history;
    private final ProcessedRequestCrudService processed;
    private final ProbeGateway probe;
    private final ChaosService chaos;
    private final Clock clock;

    @Autowired
    public ServerService(ServerCrudService servers, TopologyLinkCrudService links,
                         ServerStatusHistoryCrudService history, ProcessedRequestCrudService processed,
                         ProbeGateway probe, ChaosService chaos) {
        this(servers, links, history, processed, probe, chaos, Clock.systemUTC());
    }

    /** For tests: a fixed clock. */
    ServerService(ServerCrudService servers, TopologyLinkCrudService links, ServerStatusHistoryCrudService history,
                  ProcessedRequestCrudService processed, ProbeGateway probe, ChaosService chaos, Clock clock) {
        this.servers = servers;
        this.links = links;
        this.history = history;
        this.processed = processed;
        this.probe = probe;
        this.chaos = chaos;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ServerView> listServers() {
        List<Server> all = servers.findAll();
        Map<UUID, String> keys = all.stream().collect(Collectors.toMap(Server::id, Server::serverKey));
        List<TopologyLink> allLinks = links.findAll();
        return all.stream().map(s -> toView(s, neighbours(s.id(), allLinks, keys::get))).toList();
    }

    @Transactional(readOnly = true)
    public ServerView getServer(String serverKey) {
        Server server = servers.getByKey(serverKey);
        List<TopologyLink> own = links.findByServerId(server.id());
        return toView(server, neighbours(server.id(), own, id -> servers.getById(id).serverKey()));
    }

    /** Read from the probe, not stored. Unknown server: 404 before calling the probe. */
    @Transactional(readOnly = true)
    public MetricSample getLiveMetrics(String serverKey) {
        servers.getByKey(serverKey);
        return probe.getSnapshot(serverKey);
    }

    public ActionOutcome isolate(RemediationCommand command) {
        return remediate(command, RemediationOperation.ISOLATE);
    }

    public ActionOutcome reintegrate(RemediationCommand command) {
        return remediate(command, RemediationOperation.REINTEGRATE);
    }

    public ActionOutcome restart(RemediationCommand command) {
        return remediate(command, RemediationOperation.RESTART);
    }

    private ActionOutcome remediate(RemediationCommand command, RemediationOperation operation) {
        Optional<ProcessedRequest> done = processed.findByKey(command.idempotencyKey());
        if (done.isPresent()) {
            ProcessedRequest first = done.get();
            if (!first.sameActionAs(operation, command.serverKey())) {
                throw new ConflictException("Idempotency key " + command.idempotencyKey() + " was already used for "
                        + first.operation() + " on " + first.serverKey());
            }
            return new ActionOutcome(first.success(), first.message(), first.actionId());
        }

        Server server = servers.getByKey(command.serverKey());
        ActionOutcome outcome = switch (operation) {
            case ISOLATE -> isolate(server, command);
            case REINTEGRATE -> reintegrate(server, command);
            case RESTART -> restart(server, command);
        };
        processed.append(new ProcessedRequest(command.idempotencyKey(), operation, server.serverKey(),
                outcome.success(), outcome.message(), outcome.actionId(), clock.instant()));
        return outcome;
    }

    private ActionOutcome isolate(Server server, RemediationCommand command) {
        if (server.status() == ServerStatus.ISOLATED) {
            return nothingToDo(server.serverKey() + " is already ISOLATED");
        }
        ProbeResult result = probe.setIsolation(server.serverKey(), true, command.reason());
        if (result.success()) {
            changeStatus(server, ServerStatus.ISOLATED, command);
        }
        return outcome(result);
    }

    private ActionOutcome reintegrate(Server server, RemediationCommand command) {
        if (server.status() != ServerStatus.ISOLATED) {
            return nothingToDo(server.serverKey() + " is not ISOLATED (" + server.status() + ")");
        }
        ProbeResult result = probe.setIsolation(server.serverKey(), false, command.reason());
        if (result.success()) {
            changeStatus(server, ServerStatus.UP, command);
        }
        return outcome(result);
    }

    /** DOWN then back: two history lines. An isolated server stays isolated; a chaos running on it is over. */
    private ActionOutcome restart(Server server, RemediationCommand command) {
        ProbeResult result = probe.restartServer(server.serverKey());
        if (result.success()) {
            ServerStatus after = server.status() == ServerStatus.ISOLATED ? ServerStatus.ISOLATED : ServerStatus.UP;
            Server down = changeStatus(server, ServerStatus.DOWN, command);
            changeStatus(down, after, command);
            chaos.serverRestarted(server);
        }
        return outcome(result);
    }

    /** Updates the status and writes the history line (with commander's incident), unless it is already that status. */
    private Server changeStatus(Server server, ServerStatus newStatus, RemediationCommand command) {
        if (server.status() == newStatus) {
            return server;
        }
        Server changed = server.withStatus(newStatus);
        servers.update(changed);
        history.append(new ServerStatusChange(UUID.randomUUID(), server.id(), server.status(), newStatus,
                command.reason(), command.incidentId(), clock.instant()));
        return changed;
    }

    private static ActionOutcome outcome(ProbeResult result) {
        return new ActionOutcome(result.success(), result.message(), result.actionId());
    }

    private static ActionOutcome nothingToDo(String message) {
        return new ActionOutcome(true, message + ", nothing to do", UUID.randomUUID());
    }

    private static ServerView toView(Server server, List<String> neighbours) {
        return new ServerView(server.serverKey(), server.name(), server.zone(), server.status(), neighbours);
    }

    /** Keys of the servers linked to this one, in either direction, sorted and without duplicates. */
    private static List<String> neighbours(UUID serverId, List<TopologyLink> links, Function<UUID, String> keyOf) {
        return links.stream()
                .filter(l -> l.touches(serverId))
                .map(l -> l.fromServerId().equals(serverId) ? l.toServerId() : l.fromServerId())
                .map(keyOf)
                .distinct()
                .sorted()
                .toList();
    }
}
