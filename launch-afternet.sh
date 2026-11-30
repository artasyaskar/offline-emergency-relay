#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$REPO_ROOT/gateway/backend"
DASHBOARD_DIR="$REPO_ROOT/gateway/dashboard"
PORT="${AFTERNET_PORT:-8765}"
STATION_NAME="${AFTERNET_STATION_NAME:-AFTERNET Local Station}"

echo "============================================================"
echo "  AFTERNET Local Emergency Station Launcher (Zero Cloud)"
echo "============================================================"

if [ ! -x "$BACKEND_DIR/.venv/bin/python" ]; then
  echo "[Setup] Creating Python virtual environment and installing requirements..."
  python3 -m venv "$BACKEND_DIR/.venv"
  "$BACKEND_DIR/.venv/bin/python" -m pip install --upgrade pip
  "$BACKEND_DIR/.venv/bin/python" -m pip install -r "$BACKEND_DIR/requirements.txt"
fi

if [ ! -f "$DASHBOARD_DIR/dist/index.html" ]; then
  if command -v npm >/dev/null 2>&1; then
    echo "[Setup] Building offline React PWA (gateway/dashboard/dist)..."
    (
      cd "$DASHBOARD_DIR"
      if [ ! -d "node_modules" ]; then
        npm install
      fi
      npm run build
    )
  else
    echo "[Notice] gateway/dashboard/dist missing and npm not found; API endpoints will still start."
  fi
fi

if [ -f "$BACKEND_DIR/downloads/afternet-release.apk" ] || [ -f "$REPO_ROOT/android-app/app/build/outputs/apk/release/app-release.apk" ]; then
  echo "Offline Android APK detected — 'Get Mobile App' will serve local Wi-Fi sideloading + QR."
else
  echo "No local Android APK staged; 'Get Mobile App' will direct to GitHub Releases."
fi

# Auto-open browser once healthy (non-blocking)
(
  for _ in $(seq 1 60); do
    if command -v curl >/dev/null 2>&1 && curl -fsS "http://127.0.0.1:${PORT}/api/v1/health" >/dev/null 2>&1; then
      if command -v open >/dev/null 2>&1; then
        open "http://127.0.0.1:${PORT}" >/dev/null 2>&1 || true
      elif command -v xdg-open >/dev/null 2>&1; then
        xdg-open "http://127.0.0.1:${PORT}" >/dev/null 2>&1 || true
      fi
      break
    fi
    sleep 0.5
  done
) &

echo "Dashboard (this machine): http://127.0.0.1:${PORT}"
echo "Citizen Portal (iPhone/Android): http://<this-laptop-lan-ip>:${PORT}/?mode=sos"
echo ""

cd "$BACKEND_DIR"
export AFTERNET_ENABLE_DISCOVERY=1
export AFTERNET_STATION_NAME="$STATION_NAME"
export AFTERNET_PORT="$PORT"
exec "$BACKEND_DIR/.venv/bin/python" -m uvicorn app.main:app --host 0.0.0.0 --port "$PORT"
