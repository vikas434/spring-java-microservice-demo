#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

if [[ ! -d ".pids" ]]; then
  echo "No .pids directory found; nothing to stop."
  exit 0
fi

for pid_file in .pids/*.pid; do
  [[ -e "$pid_file" ]] || continue
  svc="$(basename "$pid_file" .pid)"
  pid="$(cat "$pid_file")"
  if kill -0 "$pid" 2>/dev/null; then
    echo "==> Stopping ${svc} (PID ${pid})..."
    kill "$pid" 2>/dev/null || true
  fi
  rm -f "$pid_file"
done

echo "All local microservices stopped."
