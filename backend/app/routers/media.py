"""Muc 3 (Nen anh): danh sach anh hai bien the + nhan upload."""
import io
import time
import uuid

from fastapi import APIRouter, HTTPException, Request
from PIL import Image

from app.media_gen import MEDIA, N_IMAGES

router = APIRouter(prefix="/api")
MAX_UPLOAD = 20 * 1024 * 1024


@router.get("/images")
def images():
    out = []
    for k in range(1, N_IMAGES + 1):
        out.append({"id": k, "thumb": f"/media/thumb/{k}.jpg", "thumb_bytes": (MEDIA / "thumb" / f"{k}.jpg").stat().st_size,
                    "icon": f"/media/icon/{k}.webp", "icon_bytes": (MEDIA / "icon" / f"{k}.webp").stat().st_size})
    return {"items": out, "upload_source": "/media/upload_source.jpg",
            "upload_source_bytes": (MEDIA / "upload_source.jpg").stat().st_size}


@router.post("/upload")
async def upload(request: Request):
    """Nhan bytes anh tho (body), giai ma that bang Pillow roi luu. Server xac nhan = response nay."""
    t0 = time.perf_counter()
    body = await request.body()
    if len(body) > MAX_UPLOAD:
        raise HTTPException(413, "Anh qua 20 MB")
    try:
        img = Image.open(io.BytesIO(body))
        img.load()
    except Exception as e:  # noqa: BLE001
        raise HTTPException(400, f"Khong giai ma duoc anh: {e}") from e
    name = f"{uuid.uuid4().hex}.{(img.format or 'bin').lower()}"
    (MEDIA / "uploads" / name).write_bytes(body)
    return {"bytes": len(body), "width": img.width, "height": img.height, "format": img.format,
            "server_ms": round((time.perf_counter() - t0) * 1000, 3)}
