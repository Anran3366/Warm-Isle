#!/usr/bin/env bash
set -euo pipefail
: "${AGENT_TOKEN:?set AGENT_TOKEN}"
AGENT_URL="${AGENT_URL:-http://172.17.0.1:3600}"
PID="test.smoke"
BASE=(-s -H "X-Agent-Token: $AGENT_TOKEN" -H "Content-Type: application/json")

cleanup() {
  curl "${BASE[@]}" -X DELETE "$AGENT_URL/v1/services/$PID?purge=1" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "== start"
curl "${BASE[@]}" -X POST "$AGENT_URL/v1/services" -d "{\"pluginId\":\"$PID\",\"image\":\"nuanyu-echo:0.1\",\"containerPort\":34001,\"healthPath\":\"/health\",\"memoryMB\":128,\"cpus\":0.1}"
echo
echo "== status"
curl "${BASE[@]}" "$AGENT_URL/v1/services/$PID"
echo
echo "== logs"
curl "${BASE[@]}" "$AGENT_URL/v1/services/$PID/logs" | head -c 300
echo
echo "== restart"
curl "${BASE[@]}" -X POST "$AGENT_URL/v1/services/$PID/restart"
echo
echo "== stop"
curl "${BASE[@]}" -X POST "$AGENT_URL/v1/services/$PID/stop"
echo
echo "PASS"
