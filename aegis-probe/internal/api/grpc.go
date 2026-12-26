// Package api is the probe's presentation layer: the gRPC ProbeService of probe.proto, translated to fleet calls.
//
// Error contract (what telemetry-dal-grpc maps on the Java side):
//   - RPCs answering ActionResult: a refusal is success=false, never a gRPC error;
//   - StopChaos of an unknown chaos is a success: it is not running, which is what the caller wants;
//   - StartChaos (answers a handle): NOT_FOUND unknown server, ALREADY_EXISTS chaos running, INVALID_ARGUMENT bad request;
//   - GetSnapshot: NOT_FOUND unknown server.
package api

import (
	"context"
	"errors"
	"fmt"
	"time"

	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"

	aegisv1 "github.com/youma2003/AegisOps/aegis-probe/gen/aegisops/v1"
	"github.com/youma2003/AegisOps/aegis-probe/internal/dal"
	"github.com/youma2003/AegisOps/aegis-probe/internal/fleet"
)

type ProbeServer struct {
	aegisv1.UnimplementedProbeServiceServer
	fleet *fleet.Fleet
}

func NewProbeServer(f *fleet.Fleet) *ProbeServer { return &ProbeServer{fleet: f} }

func (p *ProbeServer) RegisterServer(_ context.Context, r *aegisv1.RegisterServerRequest) (*aegisv1.ActionResult, error) {
	if r.GetServerId() == "" {
		return result(false, "server_id is required"), nil
	}
	p.fleet.Register(fleet.Server{ID: r.GetServerId(), Name: r.GetName(), Zone: r.GetZone(),
		BaselineCPU: r.GetBaselineCpu(), BaselineMem: r.GetBaselineMem()})
	return result(true, r.GetServerId()+" registered"), nil
}

func (p *ProbeServer) DeregisterServer(_ context.Context, r *aegisv1.ServerRef) (*aegisv1.ActionResult, error) {
	if err := p.fleet.Deregister(r.GetServerId()); err != nil {
		return result(false, refusal(err, r.GetServerId())), nil
	}
	return result(true, r.GetServerId()+" deregistered"), nil
}

func (p *ProbeServer) StartChaos(_ context.Context, r *aegisv1.ChaosRequest) (*aegisv1.ChaosHandle, error) {
	chaosType, ok := chaosTypes[r.GetType()]
	if !ok {
		return nil, status.Errorf(codes.InvalidArgument, "unsupported chaos type %s", r.GetType())
	}
	id, err := p.fleet.StartChaos(fleet.Chaos{ScenarioID: r.GetScenarioId(), ServerID: r.GetServerId(),
		Type: chaosType, Intensity: r.GetIntensity(), AttackerIPs: r.GetAttackerIps()}, int(r.GetDurationS()))
	switch {
	case errors.Is(err, fleet.ErrUnknownServer):
		return nil, status.Error(codes.NotFound, err.Error())
	case errors.Is(err, fleet.ErrChaosRunning):
		return nil, status.Error(codes.AlreadyExists, err.Error())
	case err != nil:
		return nil, status.Error(codes.InvalidArgument, err.Error())
	}
	return &aegisv1.ChaosHandle{ChaosId: id}, nil
}

func (p *ProbeServer) StopChaos(_ context.Context, h *aegisv1.ChaosHandle) (*aegisv1.ActionResult, error) {
	err := p.fleet.StopChaos(h.GetChaosId())
	if errors.Is(err, fleet.ErrUnknownChaos) { // e.g. the probe or the server was restarted since
		return result(true, h.GetChaosId()+" is not running, nothing to stop"), nil
	}
	if err != nil {
		return result(false, err.Error()), nil
	}
	return result(true, h.GetChaosId()+" stopped"), nil
}

func (p *ProbeServer) RestartServer(_ context.Context, r *aegisv1.ServerRef) (*aegisv1.ActionResult, error) {
	if err := p.fleet.Restart(r.GetServerId()); err != nil {
		return result(false, refusal(err, r.GetServerId())), nil
	}
	return result(true, r.GetServerId()+" restarted"), nil
}

func (p *ProbeServer) SetIsolation(_ context.Context, r *aegisv1.IsolationRequest) (*aegisv1.ActionResult, error) {
	if err := p.fleet.SetIsolation(r.GetServerId(), r.GetIsolated()); err != nil {
		return result(false, refusal(err, r.GetServerId())), nil
	}
	if r.GetIsolated() {
		return result(true, r.GetServerId()+" isolated"), nil
	}
	return result(true, r.GetServerId()+" reintegrated"), nil
}

func (p *ProbeServer) GetSnapshot(_ context.Context, r *aegisv1.ServerRef) (*aegisv1.MetricSample, error) {
	m, err := p.fleet.Snapshot(r.GetServerId())
	if err != nil {
		return nil, status.Error(codes.NotFound, refusal(err, r.GetServerId()))
	}
	return sample(m), nil
}

// StreamMetrics sends a sample per server every 500 ms until the client cancels.
func (p *ProbeServer) StreamMetrics(r *aegisv1.StreamMetricsRequest, stream aegisv1.ProbeService_StreamMetricsServer) error {
	ticker := time.NewTicker(500 * time.Millisecond)
	defer ticker.Stop()
	for {
		select {
		case <-stream.Context().Done():
			return nil
		case <-ticker.C:
			for _, m := range p.fleet.Metrics(r.GetServerId()) {
				if err := stream.Send(sample(m)); err != nil {
					return err
				}
			}
		}
	}
}

var chaosTypes = map[aegisv1.ChaosType]string{
	aegisv1.ChaosType_CPU_SPIKE:         fleet.CPUSpike,
	aegisv1.ChaosType_MEMORY_LEAK:       fleet.MemoryLeak,
	aegisv1.ChaosType_LATENCY_INJECTION: fleet.LatencyInjection,
	aegisv1.ChaosType_DDOS_FLOOD:        fleet.DDoSFlood,
	aegisv1.ChaosType_CRASH:             fleet.Crash,
}

func result(success bool, message string) *aegisv1.ActionResult {
	return &aegisv1.ActionResult{Success: success, Message: message, ActionId: dal.NewUUID()}
}

func refusal(err error, serverID string) string {
	if errors.Is(err, fleet.ErrUnknownServer) {
		return fmt.Sprintf("unknown server %s", serverID)
	}
	return err.Error()
}

func sample(m fleet.Metric) *aegisv1.MetricSample {
	return &aegisv1.MetricSample{
		ServerId: m.ServerID, TimestampMs: m.At.UnixMilli(), CpuPercent: m.CPUPercent, MemPercent: m.MemPercent,
		LatencyMs: m.LatencyMs, ErrorRate: m.ErrorRate, RequestsPerSec: int32(m.RequestsPerSec), Status: m.Status,
	}
}
