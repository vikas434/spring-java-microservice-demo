#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

mkdir -p .pids logs

SERVICES=(
  "product-service:8081"
  "inventory-service:8082"
  "customer-service:8083"
  "payment-service:8086"
  "notification-service:8087"
  "cart-service:8084"
  "order-service:8085"
  "api-gateway:8080"
)

if [[ ! -f "api-gateway/target/api-gateway-1.0.0-exec.jar" ]]; then
  echo "==> Executable JARs not found; building multi-module project..."
  mvn -B -DskipTests package
fi

for entry in "${SERVICES[@]}"; do
  svc="${entry%%:*}"
  port="${entry##*:}"
  pid_file=".pids/${svc}.pid"

  if [[ -f "$pid_file" ]] && kill -0 "$(cat "$pid_file")" 2>/dev/null; then
    echo "==> ${svc} already running (PID $(cat "$pid_file"), port ${port})"
    continue
  fi

  jar_path="${svc}/target/${svc}-1.0.0-exec.jar"
  echo "==> Starting ${svc} on port ${port}..."
  nohup java -Xmx256m -jar "$jar_path" > "logs/${svc}.log" 2>&1 &
  echo $! > "$pid_file"
done

echo "==> Waiting for all 8 microservices to report UP via api-gateway (:8080)..."
for _ in $(seq 1 45); do
  health_json="$(curl -fsS http://localhost:8080/api/gateway/health 2>/dev/null || true)"
  if echo "$health_json" | grep -q '"allServicesHealthy":true'; then
    echo ""
    echo "All microservices are UP and running with in-memory HashMap data stores!"
    echo "  - Interactive Dashboard : http://localhost:8080"
    echo "  - Gateway Cluster Health: http://localhost:8080/api/gateway/health"
    echo "  - Run CLI E2E Demo      : ./scripts/demo-flow.sh"
    echo "  - Stop All Services     : ./scripts/stop-all.sh"
    exit 0
  fi
  sleep 1
done

echo "WARNING: Timed out waiting for all services. Check logs/ for details."
exit 1
