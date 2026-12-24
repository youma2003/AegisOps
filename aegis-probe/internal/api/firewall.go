package api

// Kafka entry point: the probe obeys shield's firewall (topic aegis.firewall.commands,
// events/schemas/firewall-command.schema.json). IpBlockedEvent drops an IP's traffic, IpUnblockedEvent lets it back.
// Like grpc.go, it only translates messages into fleet calls.

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"time"

	"github.com/segmentio/kafka-go"

	"github.com/youma2003/AegisOps/aegis-probe/internal/dal"
)

// Topic and event names from the contracts (core Topics, EventTypes).
const (
	TopicFirewallCommands = "aegis.firewall.commands"

	eventIPBlocked   = "IpBlockedEvent"
	eventIPUnblocked = "IpUnblockedEvent"
)

// Blocklist is what the consumer needs from the fleet.
type Blocklist interface {
	BlockIP(ip, serverID string, until time.Time)
	UnblockIP(ip, serverID string)
}

// ErrBadFirewallCommand: the message is not a valid firewall command. It is logged and skipped, never retried.
var ErrBadFirewallCommand = errors.New("bad firewall command")

type firewallMessage struct {
	EventType string `json:"eventType"`
	Payload   struct {
		IP        string     `json:"ip"`
		ServerID  string     `json:"serverId"`  // absent = every server
		ExpiresAt *time.Time `json:"expiresAt"` // absent or null = permanent
	} `json:"payload"`
}

// ApplyFirewallCommand decodes one message (the JSON envelope) and applies it. It returns a short description for
// the log; other event types are ignored (applied = false, no error).
func ApplyFirewallCommand(b Blocklist, value []byte) (description string, applied bool, err error) {
	var m firewallMessage
	if err := json.Unmarshal(value, &m); err != nil {
		return "", false, fmt.Errorf("%w: %v", ErrBadFirewallCommand, err)
	}
	if m.EventType != eventIPBlocked && m.EventType != eventIPUnblocked {
		return "ignored " + m.EventType, false, nil
	}
	if m.Payload.IP == "" {
		return "", false, fmt.Errorf("%w: %s without ip", ErrBadFirewallCommand, m.EventType)
	}

	scope := m.Payload.ServerID
	if scope == "" {
		scope = "every server"
	}
	if m.EventType == eventIPUnblocked {
		b.UnblockIP(m.Payload.IP, m.Payload.ServerID)
		return fmt.Sprintf("unblocked %s on %s", m.Payload.IP, scope), true, nil
	}
	var until time.Time
	if m.Payload.ExpiresAt != nil {
		until = *m.Payload.ExpiresAt
	}
	b.BlockIP(m.Payload.IP, m.Payload.ServerID, until)
	if until.IsZero() {
		return fmt.Sprintf("blocked %s on %s, permanent", m.Payload.IP, scope), true, nil
	}
	return fmt.Sprintf("blocked %s on %s until %s", m.Payload.IP, scope, until.UTC().Format(time.RFC3339)), true, nil
}

// ConsumeFirewallCommands reads aegis.firewall.commands until ctx is done.
//
// The probe keeps its blocklist in memory, so each start REPLAYS the topic from the beginning: a fresh consumer
// group (no committed offset) + FirstOffset. Old blocks that have expired since are ignored by the fleet; a block
// followed by its unblock ends unblocked, because both have the same key (server id or "*") and so the same
// partition, read in order. The cost: one empty group per start, which Kafka deletes after its offset retention.
func ConsumeFirewallCommands(ctx context.Context, brokers []string, b Blocklist, log *slog.Logger) {
	group := "aegis-probe-" + dal.NewTraceID()
	reader := kafka.NewReader(kafka.ReaderConfig{
		Brokers:     brokers,
		GroupID:     group,
		Topic:       TopicFirewallCommands,
		StartOffset: kafka.FirstOffset,
		MaxWait:     500 * time.Millisecond,
		ErrorLogger: kafka.LoggerFunc(func(msg string, args ...any) {
			log.Warn("firewall consumer: " + fmt.Sprintf(msg, args...))
		}),
	})
	defer func() { _ = reader.Close() }()
	log.Info("firewall consumer started", "topic", TopicFirewallCommands, "group", group)

	for {
		msg, err := reader.ReadMessage(ctx)
		if err != nil {
			if ctx.Err() != nil {
				return
			}
			log.Warn("firewall consumer: read failed, retrying", "err", err)
			select {
			case <-ctx.Done():
				return
			case <-time.After(time.Second):
			}
			continue
		}
		description, applied, err := ApplyFirewallCommand(b, msg.Value)
		switch {
		case err != nil:
			log.Warn("firewall command skipped", "err", err, "partition", msg.Partition, "offset", msg.Offset)
		case applied:
			log.Info("firewall command applied", "what", description, "traceId", header(msg, "x-trace-id"))
		}
	}
}

func header(msg kafka.Message, key string) string {
	for _, h := range msg.Headers {
		if h.Key == key {
			return string(h.Value)
		}
	}
	return ""
}
