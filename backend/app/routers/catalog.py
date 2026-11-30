"""Muc 1 (Lazy loading) va muc 2 (Pagination)."""
from fastapi import APIRouter, Path, Query
from sqlalchemy import text

from app.db import engine

router = APIRouter(prefix="/api")

COLS = "id, name, category, kcal, protein_g::float AS protein_g, image_no, description"


def _like(q: str | None):
    """Chuan hoa tu khoa bang cung ham vn_norm voi cot name_norm, escape ky tu LIKE."""
    if not q or not q.strip():
        return None
    with engine.connect() as c:
        n = c.execute(text("SELECT public.vn_norm(:q)"), {"q": q}).scalar_one()
    return "%" + n.replace("\\", "\\\\").replace("%", r"\%").replace("_", r"\_") + "%"


@router.get("/catalog/all")
def catalog_all(q: str | None = None):
    """Baseline: tra toan bo danh muc trong mot response."""
    pat = _like(q)
    where = "WHERE name_norm LIKE :p" if pat else ""
    with engine.connect() as c:
        rows = c.execute(text(f"SELECT {COLS} FROM public.catalog_items {where} ORDER BY id"), {"p": pat}).mappings().all()
    return [dict(r) for r in rows]


@router.get("/catalog/page")
def catalog_page(page: int = Query(1, ge=1), limit: int = Query(50, ge=1, le=100), q: str | None = None):
    """Optimized: Page{items, page, limit, total}; mac dinh 50, toi da 100; ORDER BY id on dinh."""
    pat = _like(q)
    where = "WHERE name_norm LIKE :p" if pat else ""
    with engine.connect() as c:
        total = c.execute(text(f"SELECT count(*) FROM public.catalog_items {where}"), {"p": pat}).scalar_one()
        rows = c.execute(text(f"SELECT {COLS} FROM public.catalog_items {where} ORDER BY id LIMIT :l OFFSET :o"),
                         {"p": pat, "l": limit, "o": (page - 1) * limit}).mappings().all()
    return {"items": [dict(r) for r in rows], "page": page, "limit": limit, "total": total}


@router.get("/lazy/tab/{tab}")
def lazy_tab(tab: int = Path(..., ge=0, le=3)):
    """Du lieu cua mot tab trong app minh hoa 4 tab: 12 dong + 6 anh thumbnail."""
    names = ["Trang chủ", "Theo dõi", "AI Coach", "Hồ sơ"]
    with engine.connect() as c:
        rows = c.execute(text(f"SELECT {COLS} FROM public.catalog_items ORDER BY id LIMIT 12 OFFSET :o"),
                         {"o": tab * 12}).mappings().all()
    items = [dict(r) for r in rows]
    return {"tab": tab, "title": names[tab], "items": items,
            "images": [f"/media/thumb/{1 + (tab * 6 + i) % 60}.jpg" for i in range(6)]}
