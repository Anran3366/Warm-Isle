#!/usr/bin/env bash
set -euo pipefail
BASE="${QQBOT_BASE:-http://127.0.0.1:8080}"
: "${QQBOT_COOKIE:?set QQBOT_COOKIE}"
: "${AGENT_TOKEN:?set AGENT_TOKEN}"
echo "== service-agent smoke"
AGENT_TOKEN="$AGENT_TOKEN" bash /opt/qqbot-src/service-agent/test/smoke.sh
echo "== host plugin"
curl -s -b "$QQBOT_COOKIE" "$BASE/api/plugins/nuanyu.cover" | python3 -c 'import json,sys;d=json.load(sys.stdin);print(d["version"], d["endpoint"])'
echo "== status"
curl -s -b "$QQBOT_COOKIE" "$BASE/api/plugins/nuanyu.cover/service/status"
echo
echo "== logs"
curl -s -b "$QQBOT_COOKIE" "$BASE/api/plugins/nuanyu.cover/service/logs" | head -c 200
echo
echo "== proxy"
curl -s -b "$QQBOT_COOKIE" "$BASE/api/plugins/nuanyu.cover/service/v1/songs" | head -c 200
echo
echo "== assets"
curl -s -b "$QQBOT_COOKIE" "$BASE/api/store/admin/assets" | python3 -c 'import json,sys;d=json.load(sys.stdin);print(sum(x["size"] for x in d.get("items",[])))'
echo "PASS"
