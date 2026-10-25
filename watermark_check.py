from pathlib import Path
from traceback import format_exc
import numpy as np
from PIL import Image, ImageOps

LOG = Path(r"E:\qqbot\watermark_check.log")
out = Path(r"E:\qqbot\watermark_candidate_fast.png")

try:
    LOG.write_text("", encoding="utf-8")
    im = Image.open(out).convert("RGB")
    box = (800, 880, 1024, 1024)
    crop = im.crop(box)
    gray = crop.convert("L")
    # Extreme stretch over the narrow pale-background range.
    lo, hi = np.percentile(np.asarray(gray), [0.5, 99.5])
    stretched = ImageOps.autocontrast(gray, cutoff=0)
    stretched.resize((crop.width * 5, crop.height * 5), Image.Resampling.LANCZOS).save(
        r"E:\qqbot\watermark_seam_check.png"
    )

    arr = np.asarray(im, dtype=np.float64)
    # Compare adjacent-column differences inside the repaired patch to those
    # just outside; large edge-aligned jumps would show as a seam.
    patch = arr[928:1008, 856:1008, :].mean(axis=2)
    diffs = np.abs(np.diff(patch, axis=1))
    log(f"inside mean abs horiz diff {diffs.mean():.4f}, p99 {np.percentile(diffs,99):.4f}, max {diffs.max():.2f}")
    for x in (856, 857, 860, 1004, 1005, 1006):
        col = arr[928:1008, x, :].mean(axis=1)
        prev = arr[928:1008, x-1, :].mean(axis=1)
        log(f"seam x={x}: mean jump {np.abs(col-prev).mean():.3f}, max {np.abs(col-prev).max():.2f}")
    log("done")
except Exception:
    LOG.write_text(format_exc(), encoding="utf-8")
