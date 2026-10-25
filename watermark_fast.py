from pathlib import Path
from traceback import format_exc
import numpy as np
from PIL import Image, ImageFilter

LOG = Path(r"E:\qqbot\watermark_fast.log")
INP = Path(r"E:\qqbot\watermark_input.png")

def log(msg):
    with LOG.open("a", encoding="utf-8") as f:
        f.write(str(msg) + "\n")

def poly_features(xs, ys):
    # Normalize for a well-conditioned fit.
    xn = (xs - 932.0) / 100.0
    yn = (ys - 968.0) / 100.0
    return np.stack(
        [np.ones_like(xn), xn, yn, xn * xn, xn * yn, yn * yn],
        axis=-1,
    )

def fit_surface(values, xs, ys):
    a = poly_features(xs, ys)
    coef, *_ = np.linalg.lstsq(a, values, rcond=None)
    return coef

def eval_surface(coef, xs, ys):
    return poly_features(xs, ys) @ coef

try:
    LOG.write_text("", encoding="utf-8")
    img = Image.open(INP).convert("RGB")
    arr = np.asarray(img, dtype=np.float64)
    log(f"loaded {img.size}")

    x0, x1, y0, y1 = 856, 1008, 928, 1008
    # A generous clean ring around the watermark rectangle.
    ring_specs = [
        (856, 1008, 900, y0),      # above, extra margin
        (856, 1008, y1, 1024),     # below
        (740, 856, y0, y1),        # left
        (1008, 1024, y0, y1),      # right
    ]
    xs, ys, vals = [], [], []
    for xa, xb, ya, yb in ring_specs:
        yy, xx = np.mgrid[ya:yb, xa:xb]
        xs.append(xx.ravel())
        ys.append(yy.ravel())
        vals.append(arr[ya:yb, xa:xb].reshape(-1, 3))
    xs = np.concatenate(xs).astype(np.float64)
    ys = np.concatenate(ys).astype(np.float64)
    vals = np.concatenate(vals, axis=0)
    log(f"fit samples {len(xs)}")

    coef = fit_surface(vals, xs, ys)
    gy, gx = np.mgrid[y0:y1, x0:x1]
    bg = eval_surface(coef, gx.astype(np.float64), gy.astype(np.float64))
    log(f"surface value range {bg.min(axis=0)} .. {bg.max(axis=0)}")

    # Donor texture: clean background directly above, with its own smooth
    # surface removed so only the natural paper-like grain remains.
    dy0, dy1 = 848, y0
    donor = arr[dy0:dy1, x0:x1]
    dsy, dsx = np.mgrid[dy0:dy1, x0:x1]
    dcoef = fit_surface(donor.reshape(-1, 3), dsx.ravel().astype(np.float64), dsy.ravel().astype(np.float64))
    dsmooth = eval_surface(dcoef, dsx.astype(np.float64), dsy.astype(np.float64))
    detail = donor - dsmooth
    log(f"detail std={detail.std(axis=(0,1))} range={detail.min():.1f}..{detail.max():.1f}")

    # Feather the synthetic background into the original at the rectangle rim.
    yy, xx = np.mgrid[y0:y1, x0:x1]
    d_edge = np.minimum.reduce([yy - y0, y1 - 1 - yy, xx - x0, x1 - 1 - xx])
    alpha = np.clip(d_edge / 8.0, 0, 1)
    alpha = alpha * alpha * (3.0 - 2.0 * alpha)  # smoothstep
    alpha = alpha[..., None]

    fill = bg + detail * 0.9
    out = arr.copy()
    target = out[y0:y1, x0:x1]
    out[y0:y1, x0:x1] = target * (1.0 - alpha) + fill * alpha
    out = np.clip(np.rint(out), 0, 255).astype(np.uint8)
    log("composited")

    Image.fromarray(out, "RGB").save(r"E:\qqbot\watermark_candidate_fast.png", "PNG")
    log("saved candidate")

    crop = Image.fromarray(out, "RGB").crop((780, 860, 1024, 1024))
    crop.resize((crop.width * 4, crop.height * 4), Image.Resampling.NEAREST).save(
        r"E:\qqbot\watermark_fast_zoom.png", "PNG"
    )
    # Difference map to confirm nothing outside the watermark zone changed.
    diff = np.abs(out.astype(np.int16) - np.asarray(img, dtype=np.int16)).max(axis=2)
    ys2, xs2 = np.where(diff > 0)
    log(f"changed bbox x={xs2.min()}..{xs2.max()} y={ys2.min()}..{ys2.max()} max={diff.max()}")
    log("done")
except Exception:
    log(format_exc())
