#!/usr/bin/env bash
set -euo pipefail
BASE="${QQBOT_BASE:-http://127.0.0.1:8080}"
: "${QQBOT_COOKIE:?set QQBOT_COOKIE to the admin session cookie}"
if [[ "${1:-}" != "--yes" ]]; then
  read -r -p "回滚 nuanyu.cover 到 1.0.x 并启动旧 cover-studio？[y/N] " ans
  [[ "$ans" == "y" || "$ans" == "Y" ]] || exit 1
fi
echo "== 停 service 容器（保留数据）"
docker stop nuanyu-svc-nuanyu.cover >/dev/null 2>&1 || true
echo "== 启动旧 local cover-studio"
docker start cover-studio
echo "== 宿主回滚"
for i in 1 2 3; do
  ver=$(curl -s -b "$QQBOT_COOKIE" "$BASE/api/plugins/nuanyu.cover" | python3 -c 'import json,sys;print(json.load(sys.stdin).get("version",""))')
  echo "current=$ver"
  if [[ "$ver" == 1.0.* ]]; then
    echo "rollback done: $ver"
    exit 0
  fi
  curl -s -b "$QQBOT_COOKIE" -X POST "$BASE/api/plugins/nuanyu.cover/rollback"
  echo
done
echo "still not 1.0.x; check store/installed versions" >&2
exit 1
