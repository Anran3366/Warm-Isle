"""Pick a currently-hot song and cut a 30s segment.

Only uses NetEase's official outer stream (the same preview URL a browser would use);
full downloads are trimmed immediately and deleted. If the chart/preview is unavailable,
returns None so the caller can fall back to the local library.
"""

from __future__ import annotations

import random
import re
import subprocess
import time
from pathlib import Path

import librosa
import numpy as np
import requests

CHART_URL = "https://music.163.com/api/playlist/detail?id=3778678"
SEARCH_URL = "https://music.163.com/api/search/get"
HEADERS = {
    "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36",
    "Referer": "https://music.163.com/",
}
_cache: dict = {"ts": 0.0, "tracks": []}
_search_cache: dict = {}
MAX_BYTES = 25 * 1024 * 1024


def chart(limit: int = 200) -> list[dict]:
    if _cache["tracks"] and time.time() - _cache["ts"] < 1800:
        return _cache["tracks"][:limit]
    try:
        r = requests.get(CHART_URL, headers=HEADERS, timeout=15)
        tracks = (r.json().get("result") or {}).get("tracks") or []
        out = []
        for t in tracks:
            artists = "/".join(a.get("name", "") for a in (t.get("artists") or []))
            out.append({"id": t.get("id"), "name": t.get("name"), "artist": artists})
        out = [t for t in out if t["id"] and t["name"]]
        _cache.update(ts=time.time(), tracks=out)
        return out[:limit]
    except Exception as e:
        print(f"[trending] chart failed: {e}", flush=True)
        return _cache["tracks"][:limit]


def search(query: str, limit: int = 20) -> list[dict]:
    key = (query, limit)
    cached = _search_cache.get(key)
    if cached and time.time() - cached[0] < 900:
        return cached[1]
    for attempt in range(2):
        try:
            r = requests.get(SEARCH_URL, params={"s": query, "type": 1, "limit": limit},
                             headers=HEADERS, timeout=15)
            songs = (r.json().get("result") or {}).get("songs") or []
            out = []
            for t in songs:
                artists = "/".join(a.get("name", "") for a in (t.get("artists") or []))
                out.append({"id": t.get("id"), "name": t.get("name"), "artist": artists})
            out = [t for t in out if t["id"] and t["name"]]
            if out:
                _search_cache[key] = (time.time(), out)
                return out
        except Exception as e:
            print(f"[trending] search attempt {attempt+1} failed: {e}", flush=True)
        time.sleep(1.2)
    print(f"[trending] search empty for {query!r}", flush=True)
    return []


def _probe(song_id: int):
    url = f"https://music.163.com/song/media/outer/url?id={song_id}.mp3"
    r = requests.get(url, headers=HEADERS, timeout=15, stream=True)
    ctype = r.headers.get("Content-Type", "")
    if r.status_code != 200 or "audio" not in ctype:
        r.close()
        return None
    return r


def _duration(path: Path) -> float:
    out = subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "format=duration",
        "-of", "default=nw=1:nk=1", str(path),
    ], text=True).strip()
    return float(out or 0)


def _pick_window(raw: Path, duration: float) -> int:
    if duration <= 32:
        return 0
    y, sr = librosa.load(str(raw), sr=22050, mono=True)
    rms = librosa.feature.rms(y=y, frame_length=2048, hop_length=512)[0]
    fps = sr / 512
    sec = np.array([
        rms[int(i * fps):int((i + 1) * fps)].mean()
        for i in range(int(len(y) / sr))
    ])
    w = 30
    scored = [(float(sec[i:i + w].mean()), i) for i in range(0, max(1, len(sec) - w + 1))]
    scored.sort(reverse=True)
    starts = [i for _, i in scored[:5]] or [0]
    return random.choice(starts)


def _pitch(clip: Path) -> int:
    y, sr = librosa.load(str(clip), sr=16000, mono=True)
    f0, voiced, _ = librosa.pyin(y[: 16000 * 30], fmin=60, fmax=500, sr=sr, frame_length=2048)
    med = float(np.nanmedian(f0)) if np.any(voiced) else 0.0
    # 男声/中低音 → +12 变女声；已经是女声/高音 → 保持原调
    return 12 if med and med < 180 else 0


def pick(work_dir: Path, tries: int = 12, query: str | None = None) -> dict | None:
    tracks = search(query) if query else chart()
    if not tracks:
        tracks = chart()
    if not tracks:
        return None
    # 暖屿是中文陪聊：优先中文歌名/歌手；指定搜索时保留搜索结果
    cjk = [t for t in tracks if re.search(r"[\u4e00-\u9fff]", f"{t.get('name','')}{t.get('artist','')}")]
    if cjk and not query:
        tracks = cjk
    if query:
        q = query.strip()
        exact = [t for t in tracks if t.get("name", "").strip() == q]
        contains = [t for t in tracks if q in t.get("name", "") and t not in exact]
        tracks = exact + contains
    # 没人声/明显改版没法做目标音色：纯音乐、伴奏、DJ、remix、live 跳过
    bad = ("纯音乐", "伴奏", "卡拉ok", "karaoke", "instrumental", "off vocal",
           "dj", "remix", "live")
    vocal = [t for t in tracks if not any(w in f"{t.get('name','')}{t.get('artist','')}".lower() for w in bad)]
    if vocal:
        tracks = vocal
    if not query:
        random.shuffle(tracks)
    for t in tracks[:tries]:
        raw = work_dir / f"trend_{t['id']}.mp3"
        clip = work_dir / f"trend_{t['id']}_30s.mp3"
        try:
            r = _probe(t["id"])
            if r is None:
                continue
            total = 0
            with raw.open("wb") as f:
                for chunk in r.iter_content(65536):
                    total += len(chunk)
                    if total > MAX_BYTES:
                        raise RuntimeError("too large")
                    f.write(chunk)
            r.close()
            dur = _duration(raw)
            if dur < 10:
                continue
            start = _pick_window(raw, dur)
            subprocess.run([
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
                "-ss", str(start), "-t", "30", "-i", str(raw),
                "-vn", "-ac", "2", "-ar", "44100", "-b:a", "192k", str(clip),
            ], check=True)
            raw.unlink(missing_ok=True)
            pitch = _pitch(clip)
            print(f"[trending] picked {t['name']} / {t['artist']} start={start}s pitch={pitch} "
                  f"dur={dur:.0f}s", flush=True)
            return {"path": str(clip), "title": t["name"], "artist": t["artist"],
                    "pitch": pitch, "source": "trending"}
        except Exception as e:
            print(f"[trending] skip {t.get('name')}: {e}", flush=True)
            raw.unlink(missing_ok=True)
            clip.unlink(missing_ok=True)
    return None
