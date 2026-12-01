"""cover-studio: local HTTP service behind the 暖屿 'AI 翻唱' plugin.

Implements the plugin wire contract (apiVersion 1) with async tasks:
  POST /v1/invoke            -> {"ok":true,"pending":true,"taskId":...}
  GET  /v1/tasks/{taskId}    -> pending / done(outputs) / failed
Plus a tiny song library + upload page for the deployer.
"""

from __future__ import annotations

import base64
import hashlib
import json
import os
import queue
import random
import re
import shutil
import subprocess
import threading
import time
import uuid
from pathlib import Path

import psutil
from fastapi import FastAPI, File, Form, Header, Request, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse

from pipeline import AUDIO_EXT, CoverPipeline, SongLibrary, _ffmpeg

HOME = Path(os.getenv("COVER_HOME", "/data"))
JOBS = HOME / "jobs"
JOBS.mkdir(parents=True, exist_ok=True)
ADMIN_TOKEN = os.getenv("COVER_ADMIN_TOKEN", "")
VERSION = "1.0.0"
MAX_AUDIO_BYTES = 1_000_000
CLIP_SECONDS = 30
KEEP_SECONDS = int(os.getenv("COVER_KEEP_SECONDS", "600"))
JOB_KEEP_SECONDS = int(os.getenv("COVER_JOB_KEEP_SECONDS", "86400"))

app = FastAPI(title="cover-studio", version=VERSION)
library = SongLibrary(HOME / "input")
pipeline = CoverPipeline(HOME, HOME / "work", HOME / "output")


def _read(path: Path) -> dict | None:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return None


def _write(path: Path, data: dict) -> None:
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    tmp.replace(path)


class JobManager:
    def __init__(self) -> None:
        self.q: queue.Queue[str] = queue.Queue(maxsize=3)
        self.current: str | None = None
        threading.Thread(target=self._loop, name="cover-worker", daemon=True).start()

    def submit(self, job_id: str) -> None:
        self.q.put_nowait(job_id)

    def _loop(self) -> None:
        while True:
            job_id = self.q.get()
            self.current = job_id
            path = JOBS / f"{job_id}.json"
            try:
                job = _read(path) or {}
                job.update(state="running", started=int(time.time()))
                _write(path, job)
                cmd = ["nice", "-n", "19", "ionice", "-c", "3",
                       "python", "worker.py", "--job", str(path)]
                subprocess.run(cmd, cwd="/app", timeout=900, check=False)
                job = _read(path) or {}
                if job.get("state") not in ("done", "failed"):
                    job["state"] = "failed"
                    job["error"] = {"code": "INTERNAL", "message": "worker exited without result",
                                    "userHint": "这次没合成好，等会儿再点一次？", "retryable": True}
                    _write(path, job)
            except queue.Empty:
                pass
            except Exception as e:
                job = _read(path) or {"id": job_id}
                job["state"] = "failed"
                job["error"] = {"code": "INTERNAL", "message": str(e)[:500],
                                "userHint": "这次没合成好，等会儿再点一次？", "retryable": True}
                _write(path, job)
            finally:
                self.current = None
                self.q.task_done()

    def snapshot(self) -> dict:
        return {"queued": self.q.qsize(), "current": self.current}


manager = JobManager()


def _cleaner() -> None:
    """不落盘：生成物只留 KEEP_SECONDS 供宿主重试，之后删掉 mp3/json。"""
    while True:
        try:
            cutoff = time.time() - KEEP_SECONDS
            for p in (HOME / "output").glob("*"):
                try:
                    if p.is_file() and p.stat().st_mtime < cutoff:
                        p.unlink(missing_ok=True)
                except Exception:
                    pass
            job_cutoff = time.time() - JOB_KEEP_SECONDS
            for folder in (JOBS, JOBS / "by-invoke"):
                for p in folder.glob("*.json"):
                    try:
                        if p.stat().st_mtime < job_cutoff:
                            p.unlink(missing_ok=True)
                    except Exception:
                        pass
        except Exception:
            pass
        time.sleep(60)


threading.Thread(target=_cleaner, name="cover-cleaner", daemon=True).start()


def _cleanup_startup() -> None:
    for p in JOBS.glob("*.json"):
        job = _read(p)
        if job and job.get("state") in ("queued", "running"):
            job["state"] = "failed"
            job["error"] = {"code": "UNAVAILABLE", "message": "服务重启，任务中断",
                            "userHint": "刚才那次被打断了，再说一次？", "retryable": True}
            _write(p, job)


_cleanup_startup()


def _enqueue_prepare(song: dict, start: float = 0.0, pitch: int = 12,
                     index_rate: float = 0.6, protect: float = 0.22,
                     rms_mix_rate: float = 0.25) -> str | None:
    key = pipeline.cache_key(song, start, pitch, index_rate, protect, rms_mix_rate)
    if pipeline.cached(key):
        return None
    task_id = "t_" + uuid.uuid4().hex[:16]
    job = {
        "id": task_id, "state": "queued", "progress": 0.0, "stage": "排队中",
        "song": song["file"], "title": song["title"], "start": start, "pitch": pitch,
        "index_rate": index_rate, "protect": protect, "rms_mix_rate": rms_mix_rate,
        "created": int(time.time()), "invokeId": f"prepare-{task_id}",
    }
    _write(JOBS / f"{task_id}.json", job)
    try:
        manager.submit(task_id)
    except queue.Full:
        return None
    return task_id


def _song_by_file(name: str) -> dict | None:
    for s in library.songs():
        if s["file"] == name:
            return s
    return None


def _num(value, default, cast=float):
    if value is None or value == "":
        return default
    try:
        return cast(value)
    except (TypeError, ValueError):
        return default


def _caption(title: str, seconds: float) -> str:
    text = f"唱了《{title}》的 {int(round(seconds))} 秒"
    return text if len(text) <= 60 else f"唱了《{title}》一小段"


def _fit_audio(path: Path) -> tuple[bytes, float]:
    data = path.read_bytes()
    if len(data) <= MAX_AUDIO_BYTES:
        return data, len(data)
    tmp = path.with_suffix(".fit.mp3")
    for bitrate in ("64k", "48k", "40k", "32k"):
        _ffmpeg(["-i", str(path), "-c:a", "libmp3lame", "-b:a", bitrate,
                 "-ar", "44100", "-ac", "2", str(tmp)])
        data = tmp.read_bytes()
        if len(data) <= MAX_AUDIO_BYTES:
            return data, len(data)
    raise RuntimeError("无法压到 1MB 以内")


def _done_payload(meta: dict) -> dict:
    path = Path(meta.get("file", ""))
    if not path.exists():
        return _err("NOT_FOUND", "result expired", "这首已经清理掉了，再点一次？")
    data, size = _fit_audio(path)
    seconds = float(meta.get("duration") or 0)
    return {
        "ok": True,
        "outputs": [{
            "kind": "audio",
            "mime": "audio/mpeg",
            "durationMs": int(seconds * 1000),
            "dataBase64": base64.b64encode(data).decode("ascii"),
            "sha256": hashlib.sha256(data).hexdigest(),
        }],
        "caption": _caption(meta.get("title", "这首歌"), seconds),
        "memory": {"vars": {"song": meta.get("title", ""), "duration": int(round(seconds))}},
        "elapsedMs": int(float(meta.get("elapsed", 0)) * 1000),
    }


def _task_payload(task_id: str) -> dict:
    job = _read(JOBS / f"{task_id}.json")
    if not job:
        return {"ok": False, "error": {"code": "NOT_FOUND", "message": "task not found",
                                       "userHint": "这个任务找不到了，重新点一次？", "retryable": False}}
    state = job.get("state")
    if state == "done" and job.get("result"):
        return _done_payload(job["result"])
    if state == "failed":
        return {"ok": False, "error": job.get("error") or {
            "code": "INTERNAL", "message": "failed", "userHint": "这次没合成好，再试一次？"}}
    return {"ok": True, "pending": True, "state": state or "queued",
            "progress": job.get("progress", 0.0), "stage": job.get("stage", "排队中")}


def _err(code: str, message: str, hint: str) -> dict:
    return {"ok": False, "error": {"code": code, "message": message,
                                   "userHint": hint, "retryable": False}}


@app.get("/v1/admin/stats")
def stats(req: Request) -> dict:
    if ADMIN_TOKEN and req.headers.get("x-admin-token") != ADMIN_TOKEN:
        return _err("FORBIDDEN", "admin token required", "这个接口要管理令牌")
    states: dict[str, int] = {}
    failures = []
    files = sorted(JOBS.glob("t_*.json"), key=lambda p: p.stat().st_mtime, reverse=True)[:300]
    for p in files:
        try:
            d = _read(p)
            st = d.get("state", "?")
            states[st] = states.get(st, 0) + 1
            if st == "failed" and len(failures) < 3:
                failures.append({"title": d.get("title"), "error": (d.get("error") or {}).get("code"),
                                 "at": d.get("created")})
        except Exception:
            continue
    return {
        "ok": True, "queue": manager.snapshot(), "jobs": states,
        "outputs": len(list((HOME / "output").glob("*.mp3"))),
        "recentFailures": failures,
    }


@app.get("/health")
def health() -> dict:
    songs = library.songs()
    mem = psutil.virtual_memory()
    return {
        "ok": True,
        "version": VERSION,
        "songs": len(songs),
        "queue": manager.snapshot(),
        "memoryUsedMB": round(mem.used / 1048576),
        "models": {
            "pth": next((p.name for p in (HOME / "models").glob("*.pth")), None),
            "index": next((p.name for p in (HOME / "models").glob("*.index")), None),
        },
    }


@app.post("/v1/invoke")
async def invoke(req: Request) -> dict:
    try:
        body = await req.json()
    except Exception:
        raw = await req.body()
        print(f"[invoke] bad json len={len(raw)} ct={req.headers.get('content-type')} "
              f"te={req.headers.get('transfer-encoding')} body={raw[:300]!r}", flush=True)
        return _err("BAD_PARAMS", "request body is not json", "这次没听清，再说一次？")
    action = (body.get("action") or "sing").lower()
    params = body.get("params") or {}
    invoke_id = body.get("invokeId") or f"local-{uuid.uuid4().hex}"

    if action not in ("sing", "cover", "proactive"):
        return _err("UNSUPPORTED", f"unknown action {action}", "这个我还没学会")
    proactive = action == "proactive"

    # 幂等：同一个 invokeId 复用同一个 taskId
    rec_path = JOBS / "by-invoke" / f"{hashlib.sha1(str(invoke_id).encode()).hexdigest()}.json"
    rec_path.parent.mkdir(parents=True, exist_ok=True)
    rec = _read(rec_path)
    if rec and rec.get("taskId"):
        return _task_payload(rec["taskId"])

    if proactive:
        lead = str(params.get("lead") or "").strip()
        hint = str(params.get("song_hint") or params.get("song") or "").strip()
        ack = (lead or "我最近学了一首歌，唱给你听。") + " 你先等等哈。"
        hinted = library.find(hint) if hint else None
        task_id = "t_" + uuid.uuid4().hex[:16]
        if hinted:
            job = {
                "id": task_id, "state": "queued", "progress": 0.0, "stage": "排队中",
                "trending": False, "auto_pitch": False, "song_hint": hint,
                "song": hinted["file"], "title": hinted["title"],
                "start": _num(hinted.get("start"), 0.0),
                "pitch": _num(hinted.get("pitch"), 12, int),
                "created": int(time.time()), "invokeId": str(invoke_id),
            }
        else:
            job = {
                "id": task_id, "state": "queued", "progress": 0.0, "stage": "排队中",
                "trending": True, "auto_pitch": True, "song_hint": hint,
                "song": None, "title": None, "start": 0.0, "pitch": None,
                "created": int(time.time()), "invokeId": str(invoke_id),
            }
        _write(JOBS / f"{task_id}.json", job)
        try:
            manager.submit(task_id)
        except queue.Full:
            return _err("UNAVAILABLE", "queue full", "现在排队有点多，等会儿再试？")
        _write(rec_path, {"taskId": task_id})
        return {
            "ok": True, "pending": True, "taskId": task_id,
            "ackText": ack,
            "estimateSeconds": 300,
        }

    query = params.get("song") or params.get("title")
    song = library.find(query)
    if not song:
        # 本地没有：指定歌名走网易云搜索，没歌名走热榜；都是只取 30 秒预览。
        hint = str(query).strip() if query else ""
        task_id = "t_" + uuid.uuid4().hex[:16]
        job = {
            "id": task_id, "state": "queued", "progress": 0.0, "stage": "排队中",
            "trending": True, "auto_pitch": False, "song_hint": hint,
            "song": None, "title": hint or None, "start": 0.0, "pitch": None,
            "created": int(time.time()), "invokeId": str(invoke_id),
        }
        _write(JOBS / f"{task_id}.json", job)
        try:
            manager.submit(task_id)
        except queue.Full:
            return _err("UNAVAILABLE", "queue full", "现在排队有点多，等会儿再试？")
        _write(rec_path, {"taskId": task_id})
        return {
            "ok": True, "pending": True, "taskId": task_id,
            "ackText": "好，我去网上找找这首歌，等我一下",
            "estimateSeconds": 300,
        }

    start = _num(params.get("start"), _num(song.get("start"), 0.0))
    pitch = _num(params.get("pitch"), _num(song.get("pitch"), 12, int), int)
    index_rate = _num(params.get("index_rate"), 0.6)
    protect = _num(params.get("protect"), 0.22)
    rms_mix_rate = _num(params.get("rms_mix_rate"), 0.25)

    key = pipeline.cache_key(song, start, pitch, index_rate, protect, rms_mix_rate)
    meta = pipeline.cached(key)
    if meta and not proactive:
        return _done_payload(meta)

    task_id = "t_" + uuid.uuid4().hex[:16]
    job = {
        "id": task_id,
        "state": "queued",
        "progress": 0.0,
        "stage": "排队中",
        "song": song["file"],
        "title": song["title"],
        "start": start,
        "pitch": pitch,
        "index_rate": index_rate,
        "protect": protect,
        "rms_mix_rate": rms_mix_rate,
        "created": int(time.time()),
        "invokeId": str(invoke_id),
    }
    _write(JOBS / f"{task_id}.json", job)
    try:
        manager.submit(task_id)
    except queue.Full:
        return _err("UNAVAILABLE", "queue full", "现在排队有点多，等会儿再试？")

    _write(rec_path, {"taskId": task_id})
    return {
        "ok": True,
        "pending": True,
        "taskId": task_id,
        "ackText": ("我最近学了一首歌，唱给你听。你先等等哈。"
                    if proactive else "你先等等哈，我给你唱，好了就发你"),
        "estimateSeconds": 210,
    }


@app.get("/v1/tasks/{task_id}")
def task(task_id: str) -> dict:
    if not re.fullmatch(r"[A-Za-z0-9_\-]{4,40}", task_id or ""):
        return _err("NOT_FOUND", "bad task id", "这个任务找不到")
    return _task_payload(task_id)


@app.post("/v1/prepare")
async def prepare(req: Request) -> dict:
    body = await req.json()
    song = library.find(body.get("song"))
    if not song:
        return _err("NOT_FOUND", "song not found", "曲库里没有这首歌")
    start = _num(body.get("start"), _num(song.get("start"), 0.0))
    pitch = _num(body.get("pitch"), _num(song.get("pitch"), 12, int), int)
    index_rate = _num(body.get("index_rate"), 0.6)
    protect = _num(body.get("protect"), 0.22)
    rms_mix_rate = _num(body.get("rms_mix_rate"), 0.25)
    task_id = _enqueue_prepare(song, start, pitch, index_rate, protect, rms_mix_rate)
    return {"ok": True, "taskId": task_id, "ready": task_id is None}


@app.get("/v1/songs")
def songs() -> dict:
    return {"ok": True, "songs": [
        {k: s[k] for k in ("file", "title", "aliases", "start")} for s in library.songs()]}


@app.post("/v1/songs")
async def upload(file: UploadFile = File(...), title: str | None = Form(None),
                 x_admin_token: str | None = Header(None)) -> dict:
    if ADMIN_TOKEN and x_admin_token != ADMIN_TOKEN:
        return JSONResponse(status_code=401, content=_err("UNAUTHORIZED", "bad token", "没有上传权限"))
    suffix = Path(file.filename or "").suffix.lower()
    if suffix not in AUDIO_EXT:
        return _err("BAD_PARAMS", "unsupported audio type", "这个格式我读不了，换 mp3/wav 吧")
    name = re.sub(r"[^\w.\-]+", "_", Path(file.filename or f"song{suffix}").name)[:80]
    dest = library.input_dir / name
    with dest.open("wb") as f:
        shutil.copyfileobj(file.file, f)
    song = library.find(dest.stem) or {"file": name, "title": title or dest.stem, "start": 0.0}
    prepare_id = _enqueue_prepare(song, _num(song.get("start"), 0.0),
                                  _num(song.get("pitch"), 12, int))
    return {"ok": True, "file": name, "title": song["title"], "prepareTaskId": prepare_id}


@app.get("/v1/audio/{key}.mp3")
def audio(key: str):
    if not re.fullmatch(r"[a-f0-9]{8,32}", key):
        return JSONResponse(status_code=404, content={"ok": False})
    path = HOME / "output" / f"{key}.mp3"
    if not path.exists():
        return JSONResponse(status_code=404, content={"ok": False})
    return FileResponse(path, media_type="audio/mpeg")


@app.get("/", response_class=HTMLResponse)
def index() -> str:
    rows = "".join(
        f"<tr><td>{s['title']}</td><td>{s['file']}</td><td>{s['start']}</td></tr>"
        for s in library.songs()) or "<tr><td colspan=3>还没有歌</td></tr>"
    return f"""<!doctype html><meta charset=utf-8><title>cover-studio</title>
<style>body{{font:15px/1.6 system-ui;max-width:760px;margin:40px auto;padding:0 16px}}
td,th{{padding:6px 10px;border-bottom:1px solid #eee;text-align:left}}</style>
<h2>cover-studio</h2>
<p>上传要翻唱的歌（30 秒片段由机器人点歌时自动截取）。上传接口需要 X-Admin-Token。</p>
<input type=file id=f accept="audio/*"><button onclick=up()>上传</button> <span id=m></span>
<table><tr><th>标题</th><th>文件</th><th>起始秒</th></tr>{rows}</table>
<script>
async function up(){{
 const f=document.getElementById('f').files[0]; if(!f)return;
 const fd=new FormData(); fd.append('file',f);
 const t=document.getElementById('m'); t.textContent='上传中...';
 const r=await fetch('/v1/songs',{{method:'POST',body:fd}});
 t.textContent=(await r.json()).ok?'完成，刷新页面':'失败';
}}
</script>"""
