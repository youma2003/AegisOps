// Package fleet is the probe's business layer: the simulated servers, their metrics and traffic, and the chaos
// injected into them. It knows nothing about gRPC or Kafka.
package fleet

import (
	"errors"
	"fmt"
	"math"
	"math/rand/v2"
	"sort"
	"sync"
	"time"
)

// Chaos types, same names as the ChaosType enum of probe.proto.
const (
	CPUSpike         = "CPU_SPIKE"
	MemoryLeak       = "MEMORY_LEAK"
	LatencyInjection = "LATENCY_INJECTION"
	DDoSFlood        = "DDOS_FLOOD"
	Crash            = "CRASH"
)

// Server statuses, same values as the contracts.
const (
	StatusUp       = "UP"
	StatusDegraded = "DEGRADED"
	StatusDown     = "DOWN"
	StatusIsolated = "ISOLATED"
)

var (
	ErrUnknownServer = errors.New("unknown server")
	ErrChaosRunning  = errors.New("chaos already running on this server")
	ErrUnknownChaos  = errors.New("unknown chaos")
	ErrBadChaos      = errors.New("invalid chaos request")
)

// restartDowntime is how long a restarted server stays DOWN.
const restartDowntime = 3 * time.Second

type Server struct {
	ID          string
	Name        string
	Zone        string
	BaselineCPU float64
	BaselineMem float64
	Isolated    bool
	DownUntil   time.Time // restart in progress
}

type Chaos struct {
	ID          string
	ScenarioID  string
	ServerID    string
	Type        string
	Intensity   float64 // 0..1
	AttackerIPs []string
	StartedAt   time.Time
	Until       time.Time // zero = until StopChaos
}

// Metric is one TelemetryMetric / MetricSample.
type Metric struct {
	ServerID       string
	At             time.Time
	CPUPercent     float64
	MemPercent     float64
	LatencyMs      float64
	ErrorRate      float64
	RequestsPerSec int
	Status         string
}

type IPCount struct {
	IP       string
	Requests int
}

// Traffic is one TrafficSample: requests per source IP over a 1 s window.
type Traffic struct {
	ServerID    string
	WindowStart time.Time
	BySourceIP  []IPCount
}

// Fleet holds the simulated servers. Safe for concurrent use (gRPC calls + tick loops).
type Fleet struct {
	mu      sync.Mutex
	servers map[string]*Server
	chaos   map[string]*Chaos               // by chaos id
	blocks  map[string]map[string]time.Time // server id ("" = every server) → ip → expiry (zero = permanent)
	run     string                          // random, new at each start of the probe: makes the chaos ids unique across restarts
	nextID  int
	now     func() time.Time
	rnd     *rand.Rand
}

func New() *Fleet {
	return &Fleet{
		servers: map[string]*Server{},
		chaos:   map[string]*Chaos{},
		blocks:  map[string]map[string]time.Time{},
		run:     fmt.Sprintf("%08x", rand.Uint32()),
		nextID:  1,
		now:     time.Now,
		rnd:     rand.New(rand.NewPCG(rand.Uint64(), rand.Uint64())),
	}
}

// Register adds a server, or updates it if already there (RegisterServer is idempotent).
func (f *Fleet) Register(s Server) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if old, ok := f.servers[s.ID]; ok {
		s.Isolated, s.DownUntil = old.Isolated, old.DownUntil
	}
	f.servers[s.ID] = &s
}

// Deregister removes a server and its chaos.
func (f *Fleet) Deregister(serverID string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	if _, ok := f.servers[serverID]; !ok {
		return ErrUnknownServer
	}
	delete(f.servers, serverID)
	for id, c := range f.chaos {
		if c.ServerID == serverID {
			delete(f.chaos, id)
		}
	}
	return nil
}

// StartChaos starts a chaos on a server and returns its id (c-<run>-1, c-<run>-2...). At most one chaos per server.
func (f *Fleet) StartChaos(c Chaos, durationS int) (string, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if _, ok := f.servers[c.ServerID]; !ok {
		return "", fmt.Errorf("%w: %s", ErrUnknownServer, c.ServerID)
	}
	if c.Intensity < 0 || c.Intensity > 1 || durationS < 0 {
		return "", fmt.Errorf("%w: intensity must be 0..1, duration >= 0", ErrBadChaos)
	}
	if c.Type == DDoSFlood && len(c.AttackerIPs) == 0 {
		return "", fmt.Errorf("%w: DDOS_FLOOD needs attacker ips", ErrBadChaos)
	}
	if active := f.activeOn(c.ServerID); active != nil {
		return "", fmt.Errorf("%w: %s (%s)", ErrChaosRunning, c.ServerID, active.ID)
	}
	c.ID = fmt.Sprintf("c-%s-%d", f.run, f.nextID)
	f.nextID++
	c.StartedAt = f.now()
	if durationS > 0 {
		c.Until = c.StartedAt.Add(time.Duration(durationS) * time.Second)
	}
	f.chaos[c.ID] = &c
	return c.ID, nil
}

func (f *Fleet) StopChaos(chaosID string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	if _, ok := f.chaos[chaosID]; !ok {
		return fmt.Errorf("%w: %s", ErrUnknownChaos, chaosID)
	}
	delete(f.chaos, chaosID)
	return nil
}

// Restart takes the server DOWN for a few seconds and clears its chaos (a fresh process). Isolation is kept.
func (f *Fleet) Restart(serverID string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	s, ok := f.servers[serverID]
	if !ok {
		return ErrUnknownServer
	}
	s.DownUntil = f.now().Add(restartDowntime)
	for id, c := range f.chaos {
		if c.ServerID == serverID {
			delete(f.chaos, id)
		}
	}
	return nil
}

// SetIsolation cuts (or restores) the server from the network: an isolated server receives no traffic.
func (f *Fleet) SetIsolation(serverID string, isolated bool) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	s, ok := f.servers[serverID]
	if !ok {
		return ErrUnknownServer
	}
	s.Isolated = isolated
	return nil
}

// BlockIP drops the traffic of ip, on one server or on every server (serverID ""), until the given time
// (zero = until UnblockIP). Blocking again replaces the expiry. The server need not be registered yet: shield's
// blocks come from Kafka, independently of RegisterServer.
func (f *Fleet) BlockIP(ip, serverID string, until time.Time) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.blocks[serverID] == nil {
		f.blocks[serverID] = map[string]time.Time{}
	}
	f.blocks[serverID][ip] = until
}

// UnblockIP lets the traffic of ip through again, for the same scope it was blocked with. Unknown = no-op.
func (f *Fleet) UnblockIP(ip, serverID string) {
	f.mu.Lock()
	defer f.mu.Unlock()
	delete(f.blocks[serverID], ip)
}

func (f *Fleet) Snapshot(serverID string) (Metric, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	s, ok := f.servers[serverID]
	if !ok {
		return Metric{}, ErrUnknownServer
	}
	f.expire()
	return f.metric(s, f.now()), nil
}

// Metrics returns one sample per server (all servers if serverID is empty), sorted by server id.
func (f *Fleet) Metrics(serverID string) []Metric {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.expire()
	now := f.now()
	var out []Metric
	for _, s := range f.sorted() {
		if serverID == "" || s.ID == serverID {
			out = append(out, f.metric(s, now))
		}
	}
	return out
}

// TrafficSamples returns the last second of traffic of every server, sorted by server id.
func (f *Fleet) TrafficSamples() []Traffic {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.expire()
	now := f.now()
	window := now.Truncate(time.Second).Add(-time.Second)
	var out []Traffic
	for _, s := range f.sorted() {
		out = append(out, Traffic{ServerID: s.ID, WindowStart: window, BySourceIP: f.traffic(s, now)})
	}
	return out
}

// ---- simulation (caller holds the lock) ----

func (f *Fleet) activeOn(serverID string) *Chaos {
	for _, c := range f.chaos {
		if c.ServerID == serverID {
			return c
		}
	}
	return nil
}

// expire drops the chaos and the blocks whose time is over.
func (f *Fleet) expire() {
	now := f.now()
	for id, c := range f.chaos {
		if !c.Until.IsZero() && !now.Before(c.Until) {
			delete(f.chaos, id)
		}
	}
	for _, ips := range f.blocks {
		for ip, until := range ips {
			if !until.IsZero() && !now.Before(until) {
				delete(ips, ip)
			}
		}
	}
}

// blocked: is ip blocked on this server, by a block on the server itself or on every server?
func (f *Fleet) blocked(serverID, ip string, now time.Time) bool {
	for _, scope := range []string{serverID, ""} {
		if until, ok := f.blocks[scope][ip]; ok && (until.IsZero() || now.Before(until)) {
			return true
		}
	}
	return false
}

// reachingShare: the part (0..1) of a DDoS's attackers whose traffic still reaches the server.
func (f *Fleet) reachingShare(c *Chaos, now time.Time) float64 {
	if len(c.AttackerIPs) == 0 {
		return 1
	}
	reaching := 0
	for _, ip := range c.AttackerIPs {
		if !f.blocked(c.ServerID, ip, now) {
			reaching++
		}
	}
	return float64(reaching) / float64(len(c.AttackerIPs))
}

func (f *Fleet) sorted() []*Server {
	out := make([]*Server, 0, len(f.servers))
	for _, s := range f.servers {
		out = append(out, s)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].ID < out[j].ID })
	return out
}

func (f *Fleet) noise(amplitude float64) float64 { return (f.rnd.Float64()*2 - 1) * amplitude }

// traffic: a few normal clients, plus the attackers when a DDoS hits a reachable server. The firewall drops the
// requests of blocked IPs: they never reach the server, so they are not in its traffic.
func (f *Fleet) traffic(s *Server, now time.Time) []IPCount {
	if s.Isolated || now.Before(s.DownUntil) {
		return []IPCount{}
	}
	all := []IPCount{
		{IP: "10.0.0.15", Requests: 40 + f.rnd.IntN(20)},
		{IP: "10.0.0.22", Requests: 30 + f.rnd.IntN(20)},
		{IP: "10.0.1.7", Requests: 20 + f.rnd.IntN(10)},
	}
	if c := f.activeOn(s.ID); c != nil && c.Type == DDoSFlood {
		// intensity 0.8 → about 800 req/s per attacker, far above shield-engine's 500 threshold
		perIP := 100 + c.Intensity*900
		for _, ip := range c.AttackerIPs {
			all = append(all, IPCount{IP: ip, Requests: int(perIP + f.noise(perIP*0.1))})
		}
	}
	out := make([]IPCount, 0, len(all))
	for _, c := range all {
		if !f.blocked(s.ID, c.IP, now) {
			out = append(out, c)
		}
	}
	return out
}

func (f *Fleet) metric(s *Server, now time.Time) Metric {
	m := Metric{
		ServerID:   s.ID,
		At:         now,
		CPUPercent: s.BaselineCPU + f.noise(5),
		MemPercent: s.BaselineMem + f.noise(3),
		LatencyMs:  40 + f.noise(10),
		ErrorRate:  0.002 + f.rnd.Float64()*0.003,
		Status:     StatusUp,
	}
	for _, ip := range f.traffic(s, now) {
		m.RequestsPerSec += ip.Requests
	}

	switch {
	case s.Isolated: // first: restarting an isolated server is a planned repair, not a failure to alert on
		m.Status, m.LatencyMs, m.ErrorRate = StatusIsolated, 0, 0
		return clamp(m)
	case now.Before(s.DownUntil):
		return down(m)
	}

	if c := f.activeOn(s.ID); c != nil {
		i := c.Intensity
		switch c.Type {
		case CPUSpike:
			m.CPUPercent += i * 70
		case MemoryLeak:
			// grows with time: +1% per second at full intensity
			m.MemPercent += i * now.Sub(c.StartedAt).Seconds()
		case LatencyInjection:
			m.LatencyMs += i * 2000
		case DDoSFlood:
			// only the attackers that get through load the server: all blocked → back to normal
			i *= f.reachingShare(c, now)
			m.CPUPercent += i * 55
			m.LatencyMs += i * 1500
			m.ErrorRate += i * 0.3
		case Crash:
			return down(m)
		}
	}
	m = clamp(m)
	if m.CPUPercent > 90 || m.MemPercent > 90 || m.LatencyMs > 1000 || m.ErrorRate > 0.1 {
		m.Status = StatusDegraded
	}
	return m
}

func down(m Metric) Metric {
	m.Status, m.CPUPercent, m.LatencyMs, m.ErrorRate, m.RequestsPerSec = StatusDown, 0, 0, 1, 0
	return clamp(m)
}

func clamp(m Metric) Metric {
	m.CPUPercent = math.Max(0, math.Min(100, m.CPUPercent))
	m.MemPercent = math.Max(0, math.Min(100, m.MemPercent))
	m.LatencyMs = math.Max(0, m.LatencyMs)
	m.ErrorRate = math.Max(0, math.Min(1, m.ErrorRate))
	return m
}
