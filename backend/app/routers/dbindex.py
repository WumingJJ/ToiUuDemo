"""Muc 5 (Chi muc CSDL & tim kiem).

Hai bo bang cung schema nghiep vu, cung du lieu: bl (chi PK/UNIQUE/FK) va opt (them index toi uu).
Ca hai chay CUNG mot cau SQL (chi khac ten schema) va phai tra ve cung ket qua.
"""
import hashlib
import time
from functools import lru_cache
from pathlib import Path

from fastapi import APIRouter, HTTPException
from fastapi.responses import PlainTextResponse
from sqlalchemy import text

from app.db import engine

router = APIRouter(prefix="/api/db")
PLANS = Path(__file__).resolve().parents[2] / "plans"
SCHEMAS = {"baseline": "bl", "optimized": "opt"}

SEARCH_PAIRS = [("phở bò", "pho bo"), ("gà nướng", "ga nuong"), ("bún chả", "bun cha"), ("canh chua", "canh chua"),
                ("sữa chua nếp", "sua chua nep"), ("đậu phụ", "dau phu"), ("bò lúc lắc", "bo luc lac"),
                ("Hồ Tây", "ho tay")]

SQLS = {
    # Composite (user_id, scheduled_date DESC, started_at DESC, id DESC)
    "filter": """SELECT id, scheduled_date, started_at, title FROM {s}.workout_sessions
                 WHERE user_id = :p AND status IN ('completed', 'skipped')
                 ORDER BY scheduled_date DESC, started_at DESC, id DESC LIMIT 20""",
    # Partial (user_id, scheduled_date, id) WHERE status = 'planned'
    "partial": """SELECT id, scheduled_date, title FROM {s}.workout_sessions
                  WHERE user_id = :p AND status = 'planned' AND scheduled_date >= DATE '2025-01-01'
                  ORDER BY scheduled_date, id LIMIT 10""",
    # FK phia bang con: cac set cua mot buoi tap
    "fk_lookup": """SELECT id, exercise_no, reps, weight_kg FROM {s}.session_sets WHERE session_id = :p ORDER BY id""",
    # Xoa mot set co du lieu con (personal_records, set_feedback ON DELETE SET NULL)
    "delete": """DELETE FROM {s}.session_sets WHERE id = :p""",
    # Tim chuoi con khong dau + xep hang: prefix truoc, ten ngan truoc, roi theo ten, id
    "search": """SELECT id, name FROM {s}.foods WHERE name_norm LIKE :pat
                 ORDER BY (name_norm LIKE :prefix) DESC, length(name_norm), name_norm, id LIMIT 20""",
}
SCENARIOS = tuple(SQLS)


@lru_cache(maxsize=1)
def delete_candidates() -> list[int]:
    """200 set co ca personal_records lan set_feedback tro toi (du lieu giong het o bl va opt)."""
    with engine.connect() as c:
        return list(c.execute(text("""
            SELECT s.id FROM opt.session_sets s
            WHERE EXISTS (SELECT 1 FROM opt.personal_records r WHERE r.set_id = s.id)
              AND EXISTS (SELECT 1 FROM opt.set_feedback f WHERE f.set_id = s.id)
            ORDER BY s.id LIMIT 200""")).scalars())


def search_term(rnd: int) -> str:
    pair = SEARCH_PAIRS[(rnd // 2) % len(SEARCH_PAIRS)]
    return pair[rnd % 2]


def param_for(scenario: str, rnd: int):
    if scenario in ("filter", "partial"):
        return 1 + (rnd * 37) % 5000
    if scenario == "fk_lookup":
        return 1 + (rnd * 7919) % 300000
    if scenario == "delete":
        c = delete_candidates()
        return c[rnd % len(c)]
    return search_term(rnd)


def _bind(conn, scenario: str, p):
    if scenario != "search":
        return {"p": p}
    n = conn.execute(text("SELECT public.vn_norm(:q)"), {"q": p}).scalar_one()
    esc = n.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return {"pat": f"%{esc}%", "prefix": f"{esc}%"}


def _digest(rows) -> str:
    return hashlib.sha1(repr([tuple(r) for r in rows]).encode()).hexdigest()[:16]


def _check(variant: str, scenario: str):
    if variant not in SCHEMAS or scenario not in SQLS:
        raise HTTPException(400, f"variant {tuple(SCHEMAS)}, scenario {SCENARIOS}")


def run_once(variant: str, scenario: str, rnd: int) -> dict:
    s, p = SCHEMAS[variant], param_for(scenario, rnd)
    sql = text(SQLS[scenario].format(s=s))
    with engine.connect() as conn:
        binds = _bind(conn, scenario, p)  # chuan hoa tu khoa: ngoai vung do
        conn.rollback()
        if scenario == "delete":
            trans = conn.begin()
            try:
                pr = conn.execute(text(f"SELECT count(*) FROM {s}.personal_records WHERE set_id = :p"), binds).scalar_one()
                fb = conn.execute(text(f"SELECT count(*) FROM {s}.set_feedback WHERE set_id = :p"), binds).scalar_one()
                t0 = time.perf_counter()
                rc = conn.execute(sql, binds).rowcount  # gom ca kiem tra FK / SET NULL o bang con
                sql_ms = (time.perf_counter() - t0) * 1000
            finally:
                trans.rollback()  # phuc hoi du lieu, ngoai vung do
            return {"variant": variant, "scenario": scenario, "param": p, "sql_ms": sql_ms, "rows": rc,
                    "digest": f"deleted={rc};pr={pr};fb={fb}", "includes_commit": False}
        t0 = time.perf_counter()
        rows = conn.execute(sql, binds).all()
        sql_ms = (time.perf_counter() - t0) * 1000
        conn.rollback()
    return {"variant": variant, "scenario": scenario, "param": p, "sql_ms": sql_ms, "rows": len(rows),
            "digest": _digest(rows), "includes_commit": False,
            "preview": [str(r[1]) for r in rows[:5]] if scenario == "search" else None}


@router.get("/info")
def info():
    with engine.connect() as c:
        sizes = {r.tbl: r.cnt for r in c.execute(text("""
            SELECT schemaname || '.' || relname AS tbl, n_live_tup AS cnt FROM pg_stat_user_tables
            WHERE schemaname IN ('bl', 'opt') ORDER BY 1"""))}
        idx = [dict(r._mapping) for r in c.execute(text("""
            SELECT schemaname, tablename, indexname, pg_size_pretty(pg_relation_size((schemaname||'.'||indexname)::regclass)) AS size
            FROM pg_indexes WHERE schemaname IN ('bl', 'opt') ORDER BY 1, 2, 3"""))]
        ver = c.execute(text("SHOW server_version")).scalar_one()
    return {"postgres": ver, "tables": sizes, "indexes": idx, "scenarios": SCENARIOS,
            "sql": {k: " ".join(v.split()) for k, v in SQLS.items()}, "search_pairs": SEARCH_PAIRS,
            "delete_note": "DELETE trong transaction rieng, do xong ROLLBACK. Thoi gian KHONG gom COMMIT."}


@router.get("/run")
def run(variant: str, scenario: str, round: int = 0):
    _check(variant, scenario)
    return run_once(variant, scenario, round)


@router.get("/explain", response_class=PlainTextResponse)
def explain(variant: str, scenario: str, round: int = 0):
    """Luot chan doan rieng: EXPLAIN (ANALYZE, BUFFERS). Luu vao backend/plans/."""
    _check(variant, scenario)
    s, p = SCHEMAS[variant], param_for(scenario, round)
    with engine.connect() as conn:
        binds = _bind(conn, scenario, p)
        conn.rollback()
        trans = conn.begin()
        try:
            lines = conn.execute(text("EXPLAIN (ANALYZE, BUFFERS) " + SQLS[scenario].format(s=s)), binds).scalars().all()
        finally:
            trans.rollback()
    body = f"-- {variant} ({s}) / {scenario} / tham so = {p!r}\n" + "\n".join(lines) + "\n"
    PLANS.mkdir(exist_ok=True)
    (PLANS / f"{variant}_{scenario}.txt").write_text(body, encoding="utf-8")
    return body


@router.get("/verify")
def verify(rounds: int = 10):
    """Kiem tra hai ben tra ve cung ket qua cho moi kich ban; voi tim kiem kiem tra them cap co dau / khong dau."""
    out = []
    for sc in SCENARIOS:
        for r in range(rounds):
            a, b = run_once("baseline", sc, r), run_once("optimized", sc, r)
            out.append({"scenario": sc, "round": r, "param": a["param"], "rows": a["rows"], "same": a["digest"] == b["digest"]})
    pairs = []
    for i, (acc, plain) in enumerate(SEARCH_PAIRS):
        x, y = run_once("optimized", "search", 2 * i), run_once("optimized", "search", 2 * i + 1)
        pairs.append({"co_dau": acc, "khong_dau": plain, "rows": x["rows"], "same": x["digest"] == y["digest"], "top": x["preview"]})
    return {"all_same": all(o["same"] for o in out), "checks": out, "accent_pairs": pairs,
            "accent_all_same": all(p["same"] for p in pairs)}
