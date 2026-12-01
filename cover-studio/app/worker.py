"""One cover job, executed in its own process so torch memory is returned to the OS."""

from __future__ import annotations

import argparse
import json
import os
import sys
import traceback
from pathlib import Path


def atomic_write(path: Path, data: dict) -> None:
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    tmp.replace(path)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--job", required=True)
    args = ap.parse_args()

    os.nice(19)
    job_path = Path(args.job)
    job = json.loads(job_path.read_text(encoding="utf-8"))

    from pipeline import CoverPipeline

    home = Path(os.getenv("COVER_HOME", "/data"))
    pipe = CoverPipeline(home, home / "work", home / "output")

    def update(progress: float, stage: str) -> None:
        job["progress"] = round(float(progress), 3)
        job["stage"] = stage
        job["state"] = "running"
        atomic_write(job_path, job)

    try:
        meta = pipe.run(job, update)
        job.update(state="done", progress=1.0, stage="done", result=meta)
        atomic_write(job_path, job)
        return 0
    except KeyError as e:
        job.update(state="failed", error={
            "code": "NOT_FOUND", "message": str(e), "userHint": str(e), "retryable": False})
        atomic_write(job_path, job)
        return 0
    except Exception as e:
        traceback.print_exc()
        job.update(state="failed", error={
            "code": "INTERNAL", "message": str(e)[:800],
            "userHint": "这次没合成好，等会儿再点一次？", "retryable": True})
        atomic_write(job_path, job)
        return 1
    finally:
        tmp = job.get("_trending_path")
        if tmp:
            try:
                Path(tmp).unlink(missing_ok=True)
            except Exception:
                pass


if __name__ == "__main__":
    sys.exit(main())
