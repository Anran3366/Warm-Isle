import sys
import time
from pathlib import Path

import librosa
import numpy as np
import soundfile as sf
import torch

from rvc_loader import RvcEngine, convert_hubert

torch.set_num_threads(2)
torch.set_num_interop_threads(1)

models = Path("/data/models")
hf = models / "hubert_hf"
if not (hf / "config.json").exists():
    t = time.time()
    convert_hubert(models / "hubert_base.pt", hf)
    print(f"[hubert] converted in {time.time()-t:.1f}s")

path = sys.argv[1]
seconds = float(sys.argv[2]) if len(sys.argv) > 2 else 10.0
y, sr = librosa.load(path, sr=16000, mono=True)
y = y[: int(sr * seconds)]

t = time.time()
engine = RvcEngine(models)
print(f"[rvc] loaded in {time.time()-t:.1f}s")

t = time.time()
out, osr = engine.convert(y, pitch_shift=12)
print(f"[rvc] converted {seconds:.0f}s in {time.time()-t:.1f}s -> {out.shape} @ {osr} peak={np.abs(out).max():.3f}")

sf.write("/data/output/selftest.wav", out, osr)
print("[rvc] wrote /data/output/selftest.wav")
