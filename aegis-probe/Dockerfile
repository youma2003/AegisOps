# aegis-probe image (the simulated fleet). Build from the repository root:
#   docker build -t aegisops/aegis-probe aegis-probe
# Ports: gRPC 50051, HTTP 2112 /healthz (docs/conventions.md). Settings: see cmd/probe/main.go (PROBE_*, KAFKA_BROKERS).

# Stage 1: a static binary (no C library needed: CGO off). gen/ is committed, so no protoc here.
FROM golang:1.26-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/probe ./cmd/probe

# Stage 2: no OS, no shell, a non-root user: only the binary
FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/probe /probe
EXPOSE 50051 2112
ENTRYPOINT ["/probe"]
