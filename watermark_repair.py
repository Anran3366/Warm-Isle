from pathlib import Path
from traceback import format_exc
import numpy as np
from PIL import Image, ImageFilter

LOG = Path(r"E:\qqbot\watermark_repair.log")
INP = Path(r"E:\qqbot\watermark_input.png")

def log(msg):
    with LOG.open("a", encoding="utf-8") as f:
        f.write(str(msg) + "\n")

def resize_float(arr, size, resample=Image.Resampling.BICUBIC):
    im = Image.fromarray(np.uint8(np.clip(arr, 0, 255)))
    return np.asarray(im.resize(size, resample), dtype=np.float32)

def jacobi(field, mask, iters):
    for _ in range(iters):
        avg = (
            np.roll(field, 1, axis=0)
            + np.roll(field, -1, axis=0)
            + np.roll(field, 1, axis=1)
            + np.roll(field, -1, axis=1)
        ) * 0.25
        field[mask] = avg[mask]

try:
    LOG.write_text("", encoding="utf-8")
    img = Image.open(INP).convert("RGB")
    arr = np.asarray(img, dtype=np.float32)
    h, w = arr.shape[:2]
    log(f"image {w}x{h}")

    # Region to repair: pure background below/right of the circular artwork.
    x0, x1, y0, y1 = 856, 1008, 928, 1008
    mask_full = np.zeros((h, w), dtype=bool)
    mask_full[y0:y1, x0:x1] = True

    # Background statistics from clean neighbours (for deciding finish).
    for name, (xa, xb, ya, yb) in {
        "left": (720, 852, 940, 1000),
        "above": (860, 1004, 880, 924),
        "below": (860, 1004, 1012, 1024),
        "far-right": (1008, 1024, 940, 1000),
    }.items():
        p = arr[ya:yb, xa:xb]
        log(f"{name}: mean={p.mean(axis=(0,1))} std={p.std(axis=(0,1))}")

    # --- multiscale harmonic inpaint (smooth background reconstruction) ---
    levels = 3
    pyramid = [arr]
    for _ in range(levels):
        prev = pyramid[-1]
        pyramid.append(resize_float(prev, (prev.shape[1] // 2, prev.shape[0] // 2), Image.Resampling.BILINEAR))
    log("pyramid: " + ", ".join(f"{p.shape[1]}x{p.shape[0]}" for p in pyramid))

    masks = []
    for lev in range(levels + 1):
        m = np.zeros((h >> lev, w >> lev), dtype=bool)
        m[y0 >> lev:y1 >> lev, x0 >> lev:x1 >> lev] = True
        masks.append(m)

    field = pyramid[-1].copy()
    m = masks[-1]
    edge = np.concatenate([
        field[m][:100],
        field[~m][:1000],
    ], axis=0)
    field[m] = edge.mean(axis=0)
    jacobi(field, m, 4000)

    for lev in range(levels - 1, -1, -1):
        field = resize_float(field, (w >> lev, h >> lev), Image.Resampling.BICUBIC)
        field[~masks[lev]] = pyramid[lev][~masks[lev]]
        jacobi(field, masks[lev], 320 if lev > 0 else 450)
    harmonic = field

    smooth_arr = arr.copy()
    smooth_arr[mask_full] = harmonic[mask_full]
    Image.fromarray(np.uint8(np.clip(smooth_arr, 0, 255))).save(
        Path(r"E:\qqbot\watermark_candidate_smooth.png"), "PNG"
    )

    # --- textured finish: add clean fine texture from directly above ---
    donor = arr[y0 - 80:y0, x0:x1]
    donor_img = Image.fromarray(np.uint8(np.clip(donor, 0, 255)))
    donor_smooth = np.asarray(
        donor_img.filter(ImageFilter.GaussianBlur(radius=7)), dtype=np.float32
    )
    detail = donor - donor_smooth
    log(f"donor detail std={detail.std(axis=(0,1))} range={detail.min()}..{detail.max()}")

    yy, xx = np.mgrid[y0:y1, x0:x1]
    edge_dist = np.minimum.reduce([yy - y0, y1 - 1 - yy, xx - x0, x1 - 1 - xx])
    alpha = np.clip(edge_dist / 14.0, 0, 1)[..., None]

    textured = smooth_arr.copy()
    textured[y0:y1, x0:x1] += detail * alpha * 0.85
    textured = np.clip(textured, 0, 255)
    Image.fromarray(np.uint8(textured)).save(
        Path(r"E:\qqbot\watermark_candidate_textured.png"), "PNG"
    )

    # zoomed comparison crops (4x nearest keeps texture visible)
    for label, source in (("smooth", smooth_arr), ("textured", textured)):
        im = Image.fromarray(np.uint8(np.clip(source, 0, 255)))
        crop = im.crop((780, 860, 1024, 1024))
        crop.resize((crop.width * 4, crop.height * 4), Image.Resampling.NEAREST).save(
            Path(rf"E:\qqbot\watermark_{label}_zoom.png"), "PNG"
        )

    diff = np.abs(textured - arr).max(axis=2)
    ys, xs = np.where(diff > 1.0)
    if len(ys):
        log(f"changed bbox: x={xs.min()}..{xs.max()} y={ys.min()}..{ys.max()} maxdiff={diff.max():.1f}")
    else:
        log("no changed pixels")

    log("done")
except Exception:
    log(format_exc())
