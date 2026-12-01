"""Cover pipeline: trim -> demucs (vocals/accompaniment) -> RVC -> mix -> mp3."""

from __future__ import annotations

import hashlib
import json
import logging
import os
import random
import re
import shutil
import subprocess
import time
from pathlib import Path

import numpy as np

logger = logging.getLogger("cover.pipeline")

AUDIO_EXT = {".mp3", ".wav", ".flac", ".m4a", ".ogg", ".aac"}
CLIP_SECONDS = 30


def _norm(s: str) -> str:
    return re.sub(r"[\s\-_·《》()（）\[\]【】.,，。!！?？'\"、]+", "", s).lower()


def _ffmpeg(args: list[str], timeout: int = 600) -> None:
    cmd = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *args]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg failed: {' '.join(cmd)}\n{proc.stderr[-2000:]}")


class SongLibrary:
    def __init__(self, input_dir: Path):
        self.input_dir = input_dir
        self.input_dir.mkdir(parents=True, exist_ok=True)
        self.meta_file = input_dir / "library.json"

    def songs(self) -> list[dict]:
        meta = {}
        if self.meta_file.exists():
            try:
                raw = json.loads(self.meta_file.read_text(encoding="utf-8"))
                for item in raw.get("songs", []):
                    meta[item["file"]] = item
            except Exception:
                logger.warning("library.json parse failed", exc_info=True)
        out = []
        for p in sorted(self.input_dir.iterdir()):
            if not p.is_file() or p.suffix.lower() not in AUDIO_EXT:
                continue
            m = meta.get(p.name, {})
            out.append({
                "file": p.name,
                "path": str(p),
                "title": m.get("title") or p.stem,
                "aliases": m.get("aliases") or [],
                "start": float(m.get("start", 0)),
                "pitch": int(m.get("pitch", 12)),
            })
        return out

    def find(self, query: str | None) -> dict | None:
        songs = self.songs()
        if not songs:
            return None
        if not query:
            return songs[0]
        q = _norm(query)
        for s in songs:
            if q in {_norm(s["title"]), _norm(Path(s["file"]).stem)}:
                return s
        for s in songs:
            names = [s["title"], Path(s["file"]).stem, *s["aliases"]]
            if any(q in _norm(n) for n in names):
                return s
        best = None
        for s in songs:
            names = [s["title"], Path(s["file"]).stem, *s["aliases"]]
            for n in names:
                nn = _norm(n)
                if nn and nn in q and (best is None or len(nn) > len(best[1])):
                    best = (s, nn)
        return best[0] if best else None


def _sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def _load_mono(path: Path, sr: int) -> np.ndarray:
    import librosa

    y, _ = librosa.load(str(path), sr=sr, mono=True)
    return y


def _write_wav(path: Path, data: np.ndarray, sr: int) -> None:
    import soundfile as sf

    sf.write(str(path), data, sr, subtype="PCM_16")


class CoverPipeline:
    def __init__(self, home: Path, work_dir: Path, output_dir: Path):
        self.home = home
        self.work_dir = work_dir
        self.output_dir = output_dir
        self.work_dir.mkdir(parents=True, exist_ok=True)
        self.output_dir.mkdir(parents=True, exist_ok=True)
        self.library = SongLibrary(home / "input")
        self.models = home / "models"

    def cache_key(self, song: dict, start: float, pitch: int,
                  index_rate: float = 0.6, protect: float = 0.22,
                  rms_mix_rate: float = 0.25) -> str:
        st = os.stat(song["path"])
        raw = (f"{song['path']}|{st.st_size}|{st.st_mtime_ns}|{start:.2f}|{pitch}"
               f"|{index_rate:.2f}|{protect:.2f}|{rms_mix_rate:.2f}|{self.models.name}")
        return hashlib.sha256(raw.encode()).hexdigest()[:24]

    def cached(self, key: str) -> dict | None:
        meta_path = self.output_dir / f"{key}.json"
        if not meta_path.exists():
            return None
        try:
            meta = json.loads(meta_path.read_text(encoding="utf-8"))
        except Exception:
            return None
        if not Path(meta.get("file", "")).exists():
            return None
        return meta

    def run(self, job: dict, update) -> dict:
        t0 = time.time()
        trending_path = None
        if job.get("trending"):
            from trending import pick as pick_trending

            picked = pick_trending(self.work_dir, query=job.get("song_hint") or None)
            if picked:
                trending_path = picked["path"]
                song = {"path": trending_path, "file": Path(trending_path).name,
                        "title": picked["title"], "start": 0.0, "pitch": picked["pitch"]}
                job["_trending_path"] = trending_path
                job["title"] = picked["title"]
                job["pitch"] = picked["pitch"]
            else:
                songs = self.library.songs()
                if not songs:
                    raise KeyError("榜单暂时拿不到，曲库也是空的")
                song = random.choice(songs)
        else:
            song = self.library.find(job.get("song"))
        if not song:
            titles = [s["title"] for s in self.library.songs()[:8]]
            raise KeyError(f"没有这首歌。现在能唱：{'、'.join(titles) or '（曲库是空的）'}")

        start = float(job.get("start", song.get("start", 0)) or 0)
        auto_pitch = bool(job.get("auto_pitch"))
        pitch = int(job["pitch"]) if job.get("pitch") is not None else int(song.get("pitch", 12))
        if auto_pitch:
            pitch = 0
        index_rate = float(job.get("index_rate", 0.6))
        protect = float(job.get("protect", 0.22))
        rms_mix_rate = float(job.get("rms_mix_rate", 0.25))
        key = self.cache_key(song, start, pitch, index_rate, protect, rms_mix_rate)
        hit = None if auto_pitch else self.cached(key)
        if hit:
            update(1.0, "cached")
            return hit

        job_dir = self.work_dir / job["id"]
        if job_dir.exists():
            shutil.rmtree(job_dir)
        job_dir.mkdir(parents=True)

        clip_wav = job_dir / "clip.wav"
        update(0.05, "裁剪 30 秒")
        _ffmpeg([
            "-ss", f"{max(start, 0):.2f}", "-t", str(CLIP_SECONDS),
            "-i", song["path"], "-vn", "-ac", "2", "-ar", "44100",
            "-sample_fmt", "s16", str(clip_wav),
        ])

        update(0.12, "分离人声/伴奏")
        demucs_out = job_dir / "demucs"
        env = os.environ.copy()
        env.update({"TORCH_HOME": str(self.home / "torch"), "OMP_NUM_THREADS": "2",
                    "MKL_NUM_THREADS": "2", "OPENBLAS_NUM_THREADS": "2"})
        cmd = [
            "python", "-m", "demucs.separate", "--two-stems", "vocals",
            "-n", "htdemucs", "--segment", "7", "--jobs", "1",
            "-o", str(demucs_out), str(clip_wav),
        ]
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=1800, env=env)
        if proc.returncode != 0:
            raise RuntimeError(f"demucs failed:\n{proc.stderr[-3000:]}")
        stem_dir = demucs_out / "htdemucs" / clip_wav.stem
        vocals = stem_dir / "vocals.wav"
        accomp = stem_dir / "no_vocals.wav"
        if not vocals.exists() or not accomp.exists():
            raise RuntimeError(f"demucs 输出缺失: {stem_dir}")

        from rvc_loader import RvcEngine

        engine = RvcEngine(self.models)
        vocal16k = _load_mono(vocals, 16000)
        if auto_pitch:
            import librosa
            f0, voiced, _ = librosa.pyin(
                vocal16k.astype(np.float32), sr=16000, fmin=60, fmax=500, frame_length=2048)
            med = float(np.nanmedian(f0)) if np.any(voiced) else 0.0
            pitch = 12 if med and med < 180 else 0
            job["pitch"] = pitch
            update(0.25, f"音高判断 {pitch:+d}")
        update(0.45, f"RVC 音色转换 {pitch:+d}")
        rvc_audio, rvc_sr = engine.convert(
            vocal16k, pitch_shift=pitch, index_rate=index_rate,
            protect=protect, rms_mix_rate=rms_mix_rate)
        engine.synth.release()
        engine.hubert.model = None
        engine.rmvpe.model = None
        del engine
        import gc
        gc.collect()

        update(0.82, "合轨")
        import librosa

        acc, acc_sr = librosa.load(str(accomp), sr=44100, mono=False)
        if acc.ndim == 1:
            acc = np.stack([acc, acc])
        voc = librosa.resample(rvc_audio, orig_sr=rvc_sr, target_sr=acc_sr)
        n = acc.shape[1]
        if len(voc) < n:
            voc = np.pad(voc, (0, n - len(voc)))
        else:
            voc = voc[:n]

        rv = float(np.sqrt(np.mean(voc ** 2)) + 1e-9)
        ra = float(np.sqrt(np.mean(acc ** 2)) + 1e-9)
        gain = float(np.clip(ra / rv * 1.15, 0.25, 4.0))
        mix = acc * 1.0 + (voc * gain)[None, :] * 0.95
        peak = float(np.abs(mix).max())
        if peak > 0.98:
            mix = mix / peak * 0.98
        mix = np.clip(mix, -1.0, 1.0)
        fade = max(1, int(acc_sr * 0.03))
        if mix.shape[1] > 2 * fade:
            mix[:, :fade] *= np.linspace(0.0, 1.0, fade, dtype=np.float32)
            mix[:, -fade:] *= np.linspace(1.0, 0.0, fade, dtype=np.float32)

        update(0.92, "编码 mp3")
        mixed_wav = job_dir / "mix.wav"
        _write_wav(mixed_wav, mix.T, acc_sr)
        out_mp3 = self.output_dir / f"{key}.mp3"
        _ffmpeg(["-i", str(mixed_wav), "-c:a", "libmp3lame", "-b:a", "128k",
                 "-ar", "44100", "-ac", "2", str(out_mp3)])

        duration = n / acc_sr
        meta = {
            "key": key,
            "file": str(out_mp3),
            "title": song["title"],
            "duration": round(float(duration), 2),
            "pitch": pitch,
            "start": start,
            "bytes": out_mp3.stat().st_size,
            "elapsed": round(time.time() - t0, 2),
        }
        (self.output_dir / f"{key}.json").write_text(
            json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        shutil.rmtree(job_dir, ignore_errors=True)
        if trending_path:
            Path(trending_path).unlink(missing_ok=True)
        update(1.0, "done")
        return meta
