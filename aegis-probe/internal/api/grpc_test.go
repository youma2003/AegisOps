package api

import (
	"context"
	"testing"

	aegisv1 "github.com/youma2003/AegisOps/aegis-probe/gen/aegisops/v1"
	"github.com/youma2003/AegisOps/aegis-probe/internal/fleet"
)

// The probe forgets its chaos when it restarts, telemetry does not: its stop must succeed, or the run stays RUNNING.
func TestStopChaos_unknownChaos_isASuccess_nothingToStop(t *testing.T) {
	p := NewProbeServer(fleet.New())

	r, err := p.StopChaos(context.Background(), &aegisv1.ChaosHandle{ChaosId: "c-43"})

	if err != nil || !r.GetSuccess() {
		t.Errorf("success = %v (%s), err = %v; want a success", r.GetSuccess(), r.GetMessage(), err)
	}
}
