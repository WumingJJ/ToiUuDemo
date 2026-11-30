import shutil
from contextlib import asynccontextmanager

import anyio.to_thread
from fastapi import FastAPI
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from sqlalchemy import text

from app.db import engine
from app.media_gen import MEDIA
from app.routers import catalog, dbindex, media, pool


@asynccontextmanager
async def lifespan(_):
    # Endpoint dong bo chay trong threadpool cua AnyIO (mac dinh 40 luong).
    # Nang len 200 de thu nghiem pooling do duoc dung muc dong thoi da cau hinh.
    anyio.to_thread.current_default_thread_limiter().total_tokens = 200
    yield


app = FastAPI(title="Toi uu phan mem di dong - demo Nhom 5", lifespan=lifespan)
app.include_router(catalog.router)
app.include_router(media.router)
app.include_router(pool.router)
app.include_router(dbindex.router)
MEDIA.mkdir(exist_ok=True)
app.mount("/media", StaticFiles(directory=MEDIA), name="media")


@app.get("/health")
def health():
    try:
        with engine.connect() as c:
            counts = dict(c.execute(text("""SELECT
                (SELECT count(*) FROM public.catalog_items) AS catalog_items,
                (SELECT count(*) FROM bl.session_sets) AS bl_session_sets,
                (SELECT count(*) FROM opt.session_sets) AS opt_session_sets,
                (SELECT count(*) FROM bl.foods) AS bl_foods,
                (SELECT count(*) FROM opt.foods) AS opt_foods""")).one()._mapping)
            ver = c.execute(text("SHOW server_version")).scalar_one()
    except Exception as e:  # noqa: BLE001
        return JSONResponse({"status": "degraded", "db": str(e).splitlines()[0]}, status_code=503)
    return {"status": "ok", "postgres": ver, "counts": counts, "media_ready": (MEDIA / "icon" / "1.webp").exists()}


@app.post("/api/admin/clear-uploads")
def clear_uploads():
    shutil.rmtree(MEDIA / "uploads", ignore_errors=True)
    (MEDIA / "uploads").mkdir(parents=True, exist_ok=True)
    return {"ok": True}
