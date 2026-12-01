import io, json
import numpy as np
import pyarrow.parquet as pq
import soundfile as sf
import librosa

path = "/data/work/m4.parquet"
t = pq.read_table(path, columns=["audio", "singer", "file"])
singers = t.column("singer").to_pylist()
audios = t.column("audio").to_pylist()
files = t.column("file").to_pylist()

picked = []
for i, s in enumerate(singers):
    if s != "m4singer_Bass-1":
        continue
    raw = audios[i]["bytes"]
    y, sr = sf.read(io.BytesIO(raw), dtype="float32")
    if y.ndim > 1:
        y = y.mean(1)
    if len(y) / sr < 4:
        continue
    f0, vf, _ = librosa.pyin(y, fmin=50, fmax=400, sr=sr, frame_length=2048)
    med = float(np.nanmedian(f0)) if np.any(vf) else 0
    picked.append((i, sr, y, med, len(y) / sr, files[i]))
    print(i, files[i], "dur=%.1f" % (len(y)/sr), "f0=%.1f" % med, "rms=%.4f" % np.sqrt(np.mean(y**2)))

target_sr = 44100
out = []
for i, sr, y, med, dur, name in picked[:5]:
    y = librosa.resample(y, orig_sr=sr, target_sr=target_sr)
    out.append(y[: int(target_sr * 8)])
mix = np.concatenate(out)
if len(mix) < target_sr * 30:
    mix = np.tile(mix, int(np.ceil(target_sr * 30 / len(mix))))
mix = mix[: target_sr * 30]
peak = np.abs(mix).max()
if peak > 0:
    mix = mix / peak * 0.9
sf.write("/data/input/male_test.wav", mix, target_sr, subtype="PCM_16")
print("wrote", len(mix)/target_sr, "s")
