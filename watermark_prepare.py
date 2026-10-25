from pathlib import Path
from PIL import Image

src = Path(r"C:\Users\Administrator\.dsh\attachments\v1\objects\40\4004a8680a5084fdea772d0abfec331462cbfd1a7319c05e1ad91451e57076bf")
out = Path(r"E:\qqbot\watermark_input.png")
img = Image.open(src).convert("RGB")
img.save(out, "PNG")
print("saved", out, img.size)

# Inspection crop of the bottom-right area, enlarged for visual checks.
crop = img.crop((780, 860, 1024, 1024))
crop.resize((crop.width * 4, crop.height * 4), Image.Resampling.NEAREST).save(
    r"E:\qqbot\watermark_crop.png"
)
print("crop saved")
