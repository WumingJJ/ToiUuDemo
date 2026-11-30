"""Sinh bo anh nguon co dinh (seed) cho muc Nen anh.

- media/src/{k}.jpg      anh nguon 1600x1200 (khong phuc vu truc tiep)
- media/thumb/{k}.jpg    thumbnail 800x600 JPEG q80 (~70 KB)  -> baseline
- media/icon/{k}.webp    icon vuong 256x256 WebP q75 (~7 KB)  -> optimized
- media/upload_source.jpg anh "chup tu dien thoai" 4000x3000 JPEG q92 (vai MB) cho bai upload
"""
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageOps

MEDIA = Path(__file__).resolve().parent.parent / "media"
N_IMAGES = 60
SEED = 20261130


def _photo(rng: random.Random, w: int, h: int, grain: float) -> Image.Image:
    c1 = tuple(rng.randrange(40, 230) for _ in range(3))
    c2 = tuple(rng.randrange(20, 255) for _ in range(3))
    img = ImageOps.colorize(Image.linear_gradient("L").rotate(rng.randrange(360)).resize((w, h)), c1, c2)
    d = ImageDraw.Draw(img)
    for _ in range(14):
        x0, y0 = rng.randrange(w), rng.randrange(h)
        x1, y1 = x0 + rng.randrange(w // 8, w // 2), y0 + rng.randrange(h // 8, h // 2)
        col = tuple(rng.randrange(256) for _ in range(3))
        (d.ellipse if rng.random() < 0.6 else d.rectangle)([x0, y0, x1, y1], fill=col)
    img = img.filter(ImageFilter.GaussianBlur(w / 400))
    fine = Image.frombytes("L", (w, h), rng.randbytes(w * h)).filter(ImageFilter.GaussianBlur(0.6))
    cw, ch = w // 6, h // 6
    coarse = Image.frombytes("L", (cw, ch), rng.randbytes(cw * ch)).resize((w, h), Image.Resampling.BICUBIC)
    img = Image.blend(img, Image.merge("RGB", (coarse, coarse, coarse)), 0.14)
    return Image.blend(img, Image.merge("RGB", (fine, fine, fine)), grain)


def _square(img: Image.Image, size: int) -> Image.Image:
    return ImageOps.fit(img, (size, size), Image.Resampling.LANCZOS)


def generate() -> dict:
    rng = random.Random(SEED)
    for sub in ("src", "thumb", "icon", "uploads"):
        (MEDIA / sub).mkdir(parents=True, exist_ok=True)
    thumb_bytes = icon_bytes = 0
    for k in range(1, N_IMAGES + 1):
        src = _photo(rng, 1600, 1200, 0.135)
        src.save(MEDIA / "src" / f"{k}.jpg", quality=92)
        thumb = src.resize((800, 600), Image.Resampling.LANCZOS)
        thumb.save(MEDIA / "thumb" / f"{k}.jpg", quality=80)
        _square(src, 256).save(MEDIA / "icon" / f"{k}.webp", quality=75, method=6)
        thumb_bytes += (MEDIA / "thumb" / f"{k}.jpg").stat().st_size
        icon_bytes += (MEDIA / "icon" / f"{k}.webp").stat().st_size
    _photo(rng, 4000, 3000, 0.15).save(MEDIA / "upload_source.jpg", quality=92)
    return {
        "images": N_IMAGES,
        "thumb_avg_kb": round(thumb_bytes / N_IMAGES / 1024, 1),
        "icon_avg_kb": round(icon_bytes / N_IMAGES / 1024, 1),
        "upload_source_kb": round((MEDIA / "upload_source.jpg").stat().st_size / 1024, 1),
    }


if __name__ == "__main__":
    print(generate())
