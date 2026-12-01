"""容器内冒烟测试：不跑 RVC，只验证 API 契约和清理/统计接口。

docker exec cover-studio python /app/tests/smoke.py
"""
import os
import sys

import requests

BASE = os.getenv("COVER_URL", "http://127.0.0.1:34001")
TOKEN = os.getenv("COVER_ADMIN_TOKEN", "")


def main() -> int:
    r = requests.get(f"{BASE}/health", timeout=5)
    assert r.status_code == 200 and r.json().get("ok") is True, r.text
    print("health ok", r.json().get("songs"), "songs")

    r = requests.post(f"{BASE}/v1/invoke", json={"action": "nope", "params": {}}, timeout=5)
    assert r.json().get("error", {}).get("code") == "UNSUPPORTED", r.text
    print("unknown action rejected")

    r = requests.post(f"{BASE}/v1/invoke", json={"action": "sing", "params": {"song": "不存在的歌"}}, timeout=5)
    assert r.json().get("error", {}).get("code") == "NOT_FOUND", r.text
    print("missing song rejected")

    r = requests.get(f"{BASE}/v1/admin/stats", headers={"X-Admin-Token": TOKEN}, timeout=5)
    body = r.json()
    assert body.get("ok") is True and "queue" in body, r.text
    print("stats ok", body.get("jobs"), "failures", len(body.get("recentFailures") or []))
    return 0


if __name__ == "__main__":
    sys.exit(main())
