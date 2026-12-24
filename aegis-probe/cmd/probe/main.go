// aegis-probe (M1): simulates the server fleet, injects chaos (DDoS flood...), publishes metrics and traffic to Kafka.
//
//	gRPC ProbeService  PROBE_GRPC_ADDR  (default :50051)   called by telemetry-app (telemetry-dal-grpc)
//	HTTP /healthz      PROBE_HTTP_ADDR  (default :2112)
//	Kafka              KAFKA_BROKERS    (default localhost:9094; in compose: kafka:9092)
//	                     publishes aegis.telemetry.metrics (every PROBE_TICK_MS, default 500) and .traffic (every 1 s)
//	                     reads aegis.firewall.commands (shield's blocks: the traffic of a blocked IP is dropped)
//	Demo fleet         PROBE_SEED_SERVERS, e.g. "web-01,db-01" (optional; normally telemetry-app registers them)
package main

import (
	"context"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"

	"google.golang.org/grpc"

	aegisv1 "github.com/youma2003/AegisOps/aegis-probe/gen/aegisops/v1"
	"github.com/youma2003/AegisOps/aegis-probe/internal/api"
	"github.com/youma2003/AegisOps/aegis-probe/internal/dal"
	"github.com/youma2003/AegisOps/aegis-probe/internal/fleet"
)

func main() {
	log := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	grpcAddr := env("PROBE_GRPC_ADDR", ":50051")
	httpAddr := env("PROBE_HTTP_ADDR", ":2112")
	brokers := strings.Split(env("KAFKA_BROKERS", "localhost:9094"), ",")
	tick, err := strconv.Atoi(env("PROBE_TICK_MS", "500"))
	if err != nil || tick <= 0 {
		log.Error("PROBE_TICK_MS must be a positive number of milliseconds", "value", os.Getenv("PROBE_TICK_MS"))
		os.Exit(1)
	}

	f := fleet.New()
	for _, id := range strings.Split(os.Getenv("PROBE_SEED_SERVERS"), ",") {
		if id = strings.TrimSpace(id); id != "" {
			f.Register(fleet.Server{ID: id, Name: id, Zone: "local", BaselineCPU: 25, BaselineMem: 40})
		}
	}

	publisher := dal.NewPublisher(brokers, log)
	defer publisher.Close()
	go every(ctx, time.Duration(tick)*time.Millisecond, func() { publisher.PublishMetrics(ctx, f.Metrics("")) })
	go every(ctx, time.Second, func() { publisher.PublishTraffic(ctx, f.TrafficSamples()) }) // 1 s window (contract)
	go api.ConsumeFirewallCommands(ctx, brokers, f, log)

	lis, err := net.Listen("tcp", grpcAddr)
	if err != nil {
		log.Error("cannot listen", "addr", grpcAddr, "err", err)
		os.Exit(1)
	}
	server := grpc.NewServer()
	aegisv1.RegisterProbeServiceServer(server, api.NewProbeServer(f))
	go func() {
		if err := server.Serve(lis); err != nil {
			log.Error("grpc server stopped", "err", err)
		}
	}()

	mux := http.NewServeMux()
	mux.HandleFunc("/healthz", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ok"))
	})
	httpServer := &http.Server{Addr: httpAddr, Handler: mux}
	go func() {
		if err := httpServer.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			log.Error("http server stopped", "err", err)
		}
	}()

	log.Info("aegis-probe started", "grpc", grpcAddr, "http", httpAddr, "kafka", brokers, "tickMs", tick)
	<-ctx.Done()
	log.Info("aegis-probe stopping")
	server.GracefulStop()
	_ = httpServer.Shutdown(context.Background())
}

func every(ctx context.Context, period time.Duration, fn func()) {
	ticker := time.NewTicker(period)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			fn()
		}
	}
}

func env(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}
