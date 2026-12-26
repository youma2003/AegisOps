package fleet

import (
	"errors"
	"testing"
	"time"
)

func newFleet(t *testing.T) (*Fleet, *time.Time) {
	t.Helper()
	now := time.Date(2026, 12, 4, 10, 0, 0, 0, time.UTC)
	f := New()
	f.now = func() time.Time { return now }
	f.Register(Server{ID: "web-01", Name: "Web 01", Zone: "eu-west-1a", BaselineCPU: 20, BaselineMem: 35})
	f.Register(Server{ID: "db-01", Name: "DB 01", Zone: "eu-west-1a", BaselineCPU: 30, BaselineMem: 50})
	return f, &now
}

var ddos = Chaos{ScenarioID: "DDoS on web-01", ServerID: "web-01", Type: DDoSFlood, Intensity: 0.8,
	AttackerIPs: []string{"203.0.113.7", "198.51.100.23"}}

func requestsFrom(tr Traffic, ip string) int {
	for _, c := range tr.BySourceIP {
		if c.IP == ip {
			return c.Requests
		}
	}
	return 0
}

func trafficOf(f *Fleet, serverID string) Traffic {
	for _, tr := range f.TrafficSamples() {
		if tr.ServerID == serverID {
			return tr
		}
	}
	return Traffic{}
}

func TestDDoS_attackersExceedTheDetectionThreshold_onlyOnTheTarget(t *testing.T) {
	f, _ := newFleet(t)
	if _, err := f.StartChaos(ddos, 60); err != nil {
		t.Fatal(err)
	}

	web := trafficOf(f, "web-01")
	for _, ip := range ddos.AttackerIPs {
		if n := requestsFrom(web, ip); n <= 500 {
			t.Errorf("%s sent %d req/s, want > 500", ip, n)
		}
	}
	if n := requestsFrom(trafficOf(f, "db-01"), "203.0.113.7"); n != 0 {
		t.Errorf("db-01 got %d attacker requests, want 0", n)
	}
	if m, _ := f.Snapshot("web-01"); m.Status != StatusDegraded {
		t.Errorf("status = %s, want DEGRADED", m.Status)
	}
}

func TestOneChaosPerServer(t *testing.T) {
	f, _ := newFleet(t)
	if _, err := f.StartChaos(ddos, 0); err != nil {
		t.Fatal(err)
	}
	if _, err := f.StartChaos(Chaos{ServerID: "web-01", Type: CPUSpike, Intensity: 0.5}, 0); !errors.Is(err, ErrChaosRunning) {
		t.Errorf("err = %v, want ErrChaosRunning", err)
	}
	if _, err := f.StartChaos(Chaos{ServerID: "web-99", Type: CPUSpike, Intensity: 0.5}, 0); !errors.Is(err, ErrUnknownServer) {
		t.Errorf("err = %v, want ErrUnknownServer", err)
	}
}

func TestStopChaos_endsTheFlood(t *testing.T) {
	f, _ := newFleet(t)
	id, _ := f.StartChaos(ddos, 0)

	if err := f.StopChaos(id); err != nil {
		t.Fatal(err)
	}
	if n := requestsFrom(trafficOf(f, "web-01"), "203.0.113.7"); n != 0 {
		t.Errorf("still %d attacker requests after stop", n)
	}
	if err := f.StopChaos(id); !errors.Is(err, ErrUnknownChaos) {
		t.Errorf("second stop err = %v, want ErrUnknownChaos", err)
	}
}

func TestIsolation_dropsAllTraffic(t *testing.T) {
	f, _ := newFleet(t)
	_, _ = f.StartChaos(ddos, 0)

	_ = f.SetIsolation("web-01", true)

	if got := trafficOf(f, "web-01").BySourceIP; len(got) != 0 {
		t.Errorf("isolated server still receives %v", got)
	}
	if m, _ := f.Snapshot("web-01"); m.Status != StatusIsolated || m.RequestsPerSec != 0 {
		t.Errorf("snapshot = %+v, want ISOLATED with 0 req/s", m)
	}
}

func TestDuration_chaosExpires(t *testing.T) {
	f, now := newFleet(t)
	_, _ = f.StartChaos(ddos, 60)

	*now = now.Add(61 * time.Second)

	if n := requestsFrom(trafficOf(f, "web-01"), "203.0.113.7"); n != 0 {
		t.Errorf("chaos should have expired, got %d attacker requests", n)
	}
}

func TestRestart_downForAFewSeconds_thenUp(t *testing.T) {
	f, now := newFleet(t)
	_ = f.Restart("web-01")
	if m, _ := f.Snapshot("web-01"); m.Status != StatusDown {
		t.Errorf("status = %s, want DOWN", m.Status)
	}
	*now = now.Add(restartDowntime)
	if m, _ := f.Snapshot("web-01"); m.Status != StatusUp {
		t.Errorf("status = %s, want UP", m.Status)
	}
}

// A repair restarts an isolated server on purpose: DOWN would raise a false SERVER_DOWN alert in shield-engine.
func TestRestart_ofAnIsolatedServer_staysIsolated_butACrashedOneIsDown(t *testing.T) {
	f, _ := newFleet(t)
	_ = f.SetIsolation("db-01", true)
	_ = f.Restart("db-01")
	if m, _ := f.Snapshot("db-01"); m.Status != StatusIsolated {
		t.Errorf("isolated and restarting: status = %s, want ISOLATED", m.Status)
	}
	if _, err := f.StartChaos(Chaos{ServerID: "web-01", Type: Crash, Intensity: 1}, 0); err != nil {
		t.Fatal(err)
	}
	if m, _ := f.Snapshot("web-01"); m.Status != StatusDown {
		t.Errorf("crashed: status = %s, want DOWN", m.Status)
	}
}

func TestBlockIP_dropsTheAttackersTraffic_andAllBlockedBringsTheServerBackUp(t *testing.T) {
	f, _ := newFleet(t)
	if _, err := f.StartChaos(ddos, 0); err != nil {
		t.Fatal(err)
	}
	if m, _ := f.Snapshot("web-01"); m.Status != StatusDegraded {
		t.Fatalf("under DDoS: status %s, want DEGRADED", m.Status)
	}

	f.BlockIP("203.0.113.7", "web-01", time.Time{})
	web := trafficOf(f, "web-01")
	if n := requestsFrom(web, "203.0.113.7"); n != 0 {
		t.Errorf("blocked attacker still sends %d req/s", n)
	}
	if n := requestsFrom(web, "198.51.100.23"); n <= 500 {
		t.Errorf("unblocked attacker sends %d req/s, want > 500", n)
	}

	f.BlockIP("198.51.100.23", "web-01", time.Time{})
	m, _ := f.Snapshot("web-01")
	if m.Status != StatusUp || m.RequestsPerSec > 200 {
		t.Errorf("all attackers blocked: status %s, %d req/s; want UP with normal traffic", m.Status, m.RequestsPerSec)
	}
}

func TestBlockIP_onOneServer_doesNotTouchTheOthers_butAnEmptyServerMeansEveryServer(t *testing.T) {
	f, _ := newFleet(t)
	f.BlockIP("10.0.0.15", "web-01", time.Time{})
	if requestsFrom(trafficOf(f, "web-01"), "10.0.0.15") != 0 {
		t.Error("10.0.0.15 not blocked on web-01")
	}
	if requestsFrom(trafficOf(f, "db-01"), "10.0.0.15") == 0 {
		t.Error("a block on web-01 also dropped 10.0.0.15 on db-01")
	}

	f.BlockIP("10.0.0.22", "", time.Time{})
	for _, id := range []string{"web-01", "db-01"} {
		if requestsFrom(trafficOf(f, id), "10.0.0.22") != 0 {
			t.Errorf("a block on every server did not drop 10.0.0.22 on %s", id)
		}
	}
}

func TestUnblockIP_letsTheTrafficBackIn(t *testing.T) {
	f, _ := newFleet(t)
	if _, err := f.StartChaos(ddos, 0); err != nil {
		t.Fatal(err)
	}
	f.BlockIP("203.0.113.7", "web-01", time.Time{})
	f.UnblockIP("203.0.113.7", "web-01")
	f.UnblockIP("192.0.2.99", "web-01") // never blocked: no-op

	if n := requestsFrom(trafficOf(f, "web-01"), "203.0.113.7"); n <= 500 {
		t.Errorf("unblocked attacker sends %d req/s, want > 500 again", n)
	}
}

func TestBlockIP_expires_andAnAlreadyExpiredBlockIsIgnored(t *testing.T) {
	f, now := newFleet(t)
	f.BlockIP("10.0.0.15", "web-01", now.Add(10*time.Second))
	f.BlockIP("10.0.0.22", "web-01", now.Add(-time.Hour)) // replayed old event, already over

	web := trafficOf(f, "web-01")
	if requestsFrom(web, "10.0.0.15") != 0 {
		t.Error("10.0.0.15 not blocked before its expiry")
	}
	if requestsFrom(web, "10.0.0.22") == 0 {
		t.Error("an already-expired block still drops 10.0.0.22")
	}

	*now = now.Add(10 * time.Second)
	if requestsFrom(trafficOf(f, "web-01"), "10.0.0.15") == 0 {
		t.Error("10.0.0.15 still blocked after its expiry")
	}
}

// telemetry keeps the ids in its database: a restarted probe must not give an old id to a new chaos.
func TestChaosIDs_areNotReusedByARestartedProbe(t *testing.T) {
	before, _ := newFleet(t)
	after, _ := newFleet(t)
	oldID, _ := before.StartChaos(ddos, 0)
	newID, _ := after.StartChaos(ddos, 0)

	if oldID == newID {
		t.Errorf("both probes answered %s", oldID)
	}
}
