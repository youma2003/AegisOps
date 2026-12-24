package api

import (
	"errors"
	"testing"
	"time"
)

type call struct {
	op, ip, serverID string
	until            time.Time
}

type fakeBlocklist struct{ calls []call }

func (f *fakeBlocklist) BlockIP(ip, serverID string, until time.Time) {
	f.calls = append(f.calls, call{"block", ip, serverID, until})
}

func (f *fakeBlocklist) UnblockIP(ip, serverID string) {
	f.calls = append(f.calls, call{"unblock", ip, serverID, time.Time{}})
}

// Same shape as shield's KafkaFirewallEventPublisher output (absent fields are left out, never null).
const blockedWeb01 = `{"eventId":"bd1612c3-d532-4ebe-ac93-f675112e5514","eventType":"IpBlockedEvent","version":1,
 "occurredAt":"2026-12-24T12:00:00.000Z","traceId":"a1b2c3d4e5f6","source":"shield-app",
 "payload":{"ip":"203.0.113.7","serverId":"web-01","reason":"DDoS","incidentId":"i-1","blockedBy":"AI_COMMANDER",
 "expiresAt":"2026-12-24T13:00:00Z"}}`

func TestApply_ipBlocked_blocksOnTheServerUntilExpiresAt(t *testing.T) {
	b := &fakeBlocklist{}
	desc, applied, err := ApplyFirewallCommand(b, []byte(blockedWeb01))
	if err != nil || !applied {
		t.Fatalf("applied=%v err=%v", applied, err)
	}
	want := call{"block", "203.0.113.7", "web-01", time.Date(2026, 12, 24, 13, 0, 0, 0, time.UTC)}
	if len(b.calls) != 1 || !b.calls[0].until.Equal(want.until) || b.calls[0].ip != want.ip ||
		b.calls[0].serverID != want.serverID || b.calls[0].op != "block" {
		t.Fatalf("calls = %+v, want [%+v]", b.calls, want)
	}
	if desc != "blocked 203.0.113.7 on web-01 until 2026-12-24T13:00:00Z" {
		t.Errorf("description = %q", desc)
	}
}

func TestApply_noServerAndNoExpiry_isAPermanentBlockOnEveryServer(t *testing.T) {
	b := &fakeBlocklist{}
	_, applied, err := ApplyFirewallCommand(b, []byte(
		`{"eventType":"IpBlockedEvent","payload":{"ip":"198.51.100.23","reason":"manual","blockedBy":"ADMIN"}}`))
	if err != nil || !applied {
		t.Fatalf("applied=%v err=%v", applied, err)
	}
	if c := b.calls[0]; c.serverID != "" || !c.until.IsZero() {
		t.Errorf("call = %+v, want every server (\"\") and permanent (zero time)", c)
	}
}

func TestApply_ipUnblocked_unblocksTheSameScope(t *testing.T) {
	b := &fakeBlocklist{}
	_, applied, err := ApplyFirewallCommand(b, []byte(
		`{"eventType":"IpUnblockedEvent","payload":{"ip":"203.0.113.7","serverId":"web-01","reason":"expired"}}`))
	if err != nil || !applied {
		t.Fatalf("applied=%v err=%v", applied, err)
	}
	if c := b.calls[0]; c.op != "unblock" || c.ip != "203.0.113.7" || c.serverID != "web-01" {
		t.Errorf("call = %+v", c)
	}
}

func TestApply_otherEventTypes_areIgnored(t *testing.T) {
	b := &fakeBlocklist{}
	_, applied, err := ApplyFirewallCommand(b, []byte(`{"eventType":"SomethingNewEvent","payload":{"ip":"1.2.3.4"}}`))
	if err != nil || applied || len(b.calls) != 0 {
		t.Errorf("applied=%v err=%v calls=%v, want ignored", applied, err, b.calls)
	}
}

func TestApply_badMessages_areErrors_andChangeNothing(t *testing.T) {
	for name, value := range map[string]string{
		"not json":       `not json`,
		"no ip":          `{"eventType":"IpBlockedEvent","payload":{"reason":"x"}}`,
		"bad expiresAt":  `{"eventType":"IpBlockedEvent","payload":{"ip":"1.2.3.4","expiresAt":"tomorrow"}}`,
		"payload string": `{"eventType":"IpBlockedEvent","payload":"oops"}`,
	} {
		t.Run(name, func(t *testing.T) {
			b := &fakeBlocklist{}
			_, applied, err := ApplyFirewallCommand(b, []byte(value))
			if !errors.Is(err, ErrBadFirewallCommand) || applied || len(b.calls) != 0 {
				t.Errorf("applied=%v err=%v calls=%v, want ErrBadFirewallCommand and no call", applied, err, b.calls)
			}
		})
	}
}
