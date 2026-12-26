// Package dal is the probe's data access layer: it publishes the fleet's metrics and traffic to Kafka, wrapped in
// the common envelope (events/schemas/envelope.schema.json).
package dal

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"log/slog"
	"time"

	"github.com/segmentio/kafka-go"

	"github.com/youma2003/AegisOps/aegis-probe/internal/fleet"
)

// Topics and names from the contracts (core Topics, EventTypes, Sources, TraceIds).
const (
	TopicMetrics = "aegis.telemetry.metrics"
	TopicTraffic = "aegis.telemetry.traffic"

	eventMetric  = "TelemetryMetricEvent"
	eventTraffic = "TrafficSampleEvent"
	source       = "aegis-probe"
	traceHeader  = "x-trace-id"
)

type envelope struct {
	EventID    string `json:"eventId"`
	EventType  string `json:"eventType"`
	Version    int    `json:"version"`
	OccurredAt string `json:"occurredAt"`
	TraceID    string `json:"traceId"`
	Source     string `json:"source"`
	Payload    any    `json:"payload"`
}

type metricPayload struct {
	ServerID       string  `json:"serverId"`
	CPUPercent     float64 `json:"cpuPercent"`
	MemPercent     float64 `json:"memPercent"`
	LatencyMs      float64 `json:"latencyMs"`
	ErrorRate      float64 `json:"errorRate"`
	RequestsPerSec int     `json:"requestsPerSec"`
	Status         string  `json:"status"`
}

type ipCount struct {
	IP       string `json:"ip"`
	Requests int    `json:"requests"`
}

type trafficPayload struct {
	ServerID      string    `json:"serverId"`
	WindowStart   string    `json:"windowStart"`
	WindowSeconds int       `json:"windowSeconds"`
	BySourceIP    []ipCount `json:"bySourceIp"`
}

// Publisher writes to Kafka. Writes are async: a slow or absent broker never blocks the simulation, errors are logged.
type Publisher struct {
	writer *kafka.Writer
	log    *slog.Logger
}

func NewPublisher(brokers []string, log *slog.Logger) *Publisher {
	return &Publisher{
		log: log,
		writer: &kafka.Writer{
			Addr:                   kafka.TCP(brokers...),
			Balancer:               &kafka.Hash{},    // same server id → same partition → ordered per server
			RequiredAcks:           kafka.RequireAll, // contract; kafka-go's default is no acknowledgement at all
			Async:                  true,
			BatchTimeout:           50 * time.Millisecond,
			AllowAutoTopicCreation: true,
			Completion: func(msgs []kafka.Message, err error) {
				if err != nil {
					log.Warn("kafka write failed", "messages", len(msgs), "err", err)
				}
			},
		},
	}
}

func (p *Publisher) Close() error { return p.writer.Close() }

func (p *Publisher) PublishMetrics(ctx context.Context, metrics []fleet.Metric) {
	msgs := make([]kafka.Message, 0, len(metrics))
	for _, m := range metrics {
		msgs = append(msgs, message(TopicMetrics, m.ServerID, eventMetric, m.At, metricPayload{
			ServerID: m.ServerID, CPUPercent: round(m.CPUPercent, 1), MemPercent: round(m.MemPercent, 1),
			LatencyMs: round(m.LatencyMs, 1), ErrorRate: round(m.ErrorRate, 4), RequestsPerSec: m.RequestsPerSec,
			Status: m.Status,
		}))
	}
	p.write(ctx, msgs)
}

func (p *Publisher) PublishTraffic(ctx context.Context, samples []fleet.Traffic) {
	msgs := make([]kafka.Message, 0, len(samples))
	for _, s := range samples {
		counts := make([]ipCount, 0, len(s.BySourceIP))
		for _, c := range s.BySourceIP {
			counts = append(counts, ipCount{IP: c.IP, Requests: c.Requests})
		}
		msgs = append(msgs, message(TopicTraffic, s.ServerID, eventTraffic, time.Now(), trafficPayload{
			ServerID: s.ServerID, WindowStart: s.WindowStart.UTC().Format(time.RFC3339), WindowSeconds: 1,
			BySourceIP: counts,
		}))
	}
	p.write(ctx, msgs)
}

func (p *Publisher) write(ctx context.Context, msgs []kafka.Message) {
	if len(msgs) == 0 {
		return
	}
	if err := p.writer.WriteMessages(ctx, msgs...); err != nil {
		p.log.Warn("kafka write failed", "err", err)
	}
}

// message builds one record: key = server id (contract), envelope as JSON value, trace id also as a header.
func message(topic, serverID, eventType string, at time.Time, payload any) kafka.Message {
	traceID := NewTraceID()
	value, err := json.Marshal(envelope{
		EventID: NewUUID(), EventType: eventType, Version: 1,
		OccurredAt: at.UTC().Format("2006-01-02T15:04:05.000Z"),
		TraceID:    traceID, Source: source, Payload: payload,
	})
	if err != nil {
		panic(fmt.Sprintf("envelope not serializable: %v", err)) // only our own structs: a bug, not a runtime case
	}
	return kafka.Message{
		Topic:   topic,
		Key:     []byte(serverID),
		Value:   value,
		Headers: []kafka.Header{{Key: traceHeader, Value: []byte(traceID)}},
	}
}

// NewTraceID: 12 lowercase hex characters, like TraceIds.newTraceId() on the Java side.
func NewTraceID() string {
	b := make([]byte, 6)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

// NewUUID: a random (version 4) UUID.
func NewUUID() string {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	b[6] = b[6]&0x0f | 0x40
	b[8] = b[8]&0x3f | 0x80
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[0:4], b[4:6], b[6:8], b[8:10], b[10:16])
}

func round(v float64, digits int) float64 {
	p := 1.0
	for range digits {
		p *= 10
	}
	return float64(int64(v*p+0.5)) / p
}
