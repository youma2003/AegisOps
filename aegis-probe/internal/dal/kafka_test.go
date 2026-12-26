package dal

import (
	"io"
	"log/slog"
	"testing"

	"github.com/segmentio/kafka-go"
)

// kafka-go waits for no acknowledgement unless told to: a message the broker did not store would be lost silently.
func TestPublisher_waitsForKafkasAcknowledgement(t *testing.T) {
	p := NewPublisher([]string{"localhost:9094"}, slog.New(slog.NewTextHandler(io.Discard, nil)))
	defer func() { _ = p.Close() }()

	if p.writer.RequiredAcks != kafka.RequireAll {
		t.Fatalf("RequiredAcks = %v, want all (contracts: producers use acks=all)", p.writer.RequiredAcks)
	}
}
