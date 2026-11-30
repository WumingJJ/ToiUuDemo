"""Muc 4 (Connection pooling) - thu nghiem tren PostgreSQL LOCAL.

Bien the (moi bien the co engine rieng de dem su kien doc lap):
  null    : NullPool  -> moi lan checkout mo mot ket noi vat ly moi, tra la dong
  queue   : QueuePool + pool_pre_ping
  hold    : QueuePool, giu ket noi da checkout trong luc cho "tac vu ngoai" (thay Gemini)
  release : QueuePool, xong phan DB thi tra ket noi roi moi cho tac vu ngoai
"""
import hashlib
import threading
import time
from concurrent.futures import ThreadPoolExecutor

from fastapi import APIRouter, HTTPException, Query
from fastapi.responses import JSONResponse
from sqlalchemy import create_engine, event, exc, text
from sqlalchemy.pool import NullPool, QueuePool

from app.db import DATABASE_URL
from app.db import engine as main_engine

router = APIRouter(prefix="/api/pool")

CONFIG = {"pool_size": 5, "max_overflow": 5, "pool_timeout": 2.0, "pool_pre_ping": True}
VARIANTS = ("null", "queue", "hold", "release")
WORK_SQL = text("SELECT count(*) AS n, sum(kcal) AS kcal FROM public.catalog_items WHERE id BETWEEN :a AND :a + 199")
CONTEXT_SQL = text("SELECT name FROM public.catalog_items WHERE id BETWEEN :a AND :a + 9 ORDER BY id")


class Stats:
    def __init__(self):
        self.lock = threading.Lock()
        self.reset()

    def reset(self):
        self.new_connections = self.checkouts = self.checkins = self.held = self.max_held = self.timeouts = 0

    def snapshot(self):
        with self.lock:
            return {k: getattr(self, k) for k in ("new_connections", "checkouts", "checkins", "held", "max_held", "timeouts")}


class Lab:
    def __init__(self, variant: str):
        self.variant, self.stats = variant, Stats()
        self.engine = self._make()

    def _make(self):
        if self.variant == "null":
            eng = create_engine(DATABASE_URL, poolclass=NullPool)
        else:
            eng = create_engine(DATABASE_URL, poolclass=QueuePool, pool_size=CONFIG["pool_size"],
                                max_overflow=CONFIG["max_overflow"], pool_timeout=CONFIG["pool_timeout"],
                                pool_pre_ping=CONFIG["pool_pre_ping"])
        st = self.stats

        @event.listens_for(eng, "connect")
        def _connect(*_):
            with st.lock:
                st.new_connections += 1

        @event.listens_for(eng, "checkout")
        def _checkout(*_):
            with st.lock:
                st.checkouts += 1
                st.held += 1
                st.max_held = max(st.max_held, st.held)

        @event.listens_for(eng, "checkin")
        def _checkin(*_):
            with st.lock:
                st.checkins += 1
                st.held -= 1
        return eng

    def reset(self):
        self.engine.dispose()
        self.engine = self._make()
        self.stats.reset()


LABS = {v: Lab(v) for v in VARIANTS}


def _acquire(lab: Lab):
    t0 = time.perf_counter()
    conn = lab.engine.connect()
    return conn, (time.perf_counter() - t0) * 1000


def do_query(variant: str, req: int) -> dict:
    """Mot request: lay ket noi, chay 1 truy van, tra ket noi."""
    lab, t0 = LABS[variant], time.perf_counter()
    try:
        conn, wait_ms = _acquire(lab)
    except exc.TimeoutError:
        with lab.stats.lock:
            lab.stats.timeouts += 1
        return {"ok": False, "timeout": True, "total_ms": (time.perf_counter() - t0) * 1000}
    with conn:
        r = conn.execute(WORK_SQL, {"a": 1 + (req * 53) % 9800}).one()
    return {"ok": True, "timeout": False, "wait_ms": wait_ms, "total_ms": (time.perf_counter() - t0) * 1000,
            "result": f"{r.n}:{r.kcal}"}


def _answer(names: list[str], req: int) -> str:
    return hashlib.sha1(("|".join(names) + f"#{req}").encode()).hexdigest()[:16]


def do_chat(variant: str, run_id: str, req: int, wait_ms: int) -> dict:
    """Mo phong 1 tin nhan AI Coach: doc ngu canh -> cho tac vu ngoai (co dinh) -> ghi cau tra loi.
    hold: giu ket noi suot qua trinh. release: tra ket noi truoc khi cho, mo lai de ghi."""
    lab, t0, waits = LABS[variant], time.perf_counter(), []
    a = 1 + (req * 97) % 9900
    try:
        if variant == "hold":
            conn, w = _acquire(lab)
            waits.append(w)
            with conn, conn.begin():
                names = list(conn.execute(CONTEXT_SQL, {"a": a}).scalars())
                time.sleep(wait_ms / 1000)  # "goi Gemini" trong khi van giu ket noi + transaction
                ans = _answer(names, req)
                conn.execute(text("INSERT INTO public.pool_chat_log (run_id, req_no, answer) VALUES (:r, :n, :a)"),
                             {"r": run_id, "n": req, "a": ans})
        else:
            conn, w = _acquire(lab)
            waits.append(w)
            with conn, conn.begin():
                names = list(conn.execute(CONTEXT_SQL, {"a": a}).scalars())
            time.sleep(wait_ms / 1000)  # ket noi da tra ve pool
            ans = _answer(names, req)
            conn, w = _acquire(lab)
            waits.append(w)
            with conn, conn.begin():
                conn.execute(text("INSERT INTO public.pool_chat_log (run_id, req_no, answer) VALUES (:r, :n, :a)"),
                             {"r": run_id, "n": req, "a": ans})
    except exc.TimeoutError:
        with lab.stats.lock:
            lab.stats.timeouts += 1
        return {"ok": False, "timeout": True, "wait_ms": sum(waits), "total_ms": (time.perf_counter() - t0) * 1000}
    return {"ok": True, "timeout": False, "wait_ms": sum(waits), "total_ms": (time.perf_counter() - t0) * 1000, "answer": ans}


def _check(variant: str, allowed=VARIANTS):
    if variant not in allowed:
        raise HTTPException(400, f"variant phai la mot trong {allowed}")


def _mark(variant: str) -> dict:
    """Bat dau cua so do: max_held tinh lai tu so ket noi dang bi giu hien tai."""
    st = LABS[variant].stats
    with st.lock:
        st.max_held = st.held
    return st.snapshot()


@router.get("/config")
def config():
    return {**CONFIG, "variants": VARIANTS, "database": "PostgreSQL local (khong TLS)",
            "threadpool_tokens": 200}


@router.post("/reset")
def reset(variant: str, pool_size: int | None = None, max_overflow: int | None = None, pool_timeout: float | None = None):
    """Dong toan bo ket noi cua bien the va xoa bo dem. Thay cau hinh pool neu truyen vao (ap dung cho ca 3 bien the QueuePool)."""
    _check(variant)
    for k, v in (("pool_size", pool_size), ("max_overflow", max_overflow), ("pool_timeout", pool_timeout)):
        if v is not None:
            CONFIG[k] = v
    LABS[variant].reset()
    return {"variant": variant, "config": CONFIG}


@router.post("/mark")
def mark(variant: str):
    _check(variant)
    return _mark(variant)


@router.get("/stats")
def stats(variant: str):
    _check(variant)
    return LABS[variant].stats.snapshot()


@router.get("/query")
def query(variant: str, req: int = 0):
    _check(variant)
    r = do_query(variant, req)
    return r if r["ok"] else JSONResponse(r, status_code=503)


@router.get("/chat")
def chat(variant: str, run_id: str, req: int = 0, wait_ms: int = Query(800, ge=0, le=10000)):
    _check(variant, ("hold", "release"))
    r = do_chat(variant, run_id, req, wait_ms)
    return r if r["ok"] else JSONResponse(r, status_code=503)


@router.get("/chat_result")
def chat_result(run_id: str):
    """Ket qua nghiep vu cua mot lan chay: so dong ghi + bam cua (req_no, answer)."""
    with main_engine.connect() as c:
        rows = c.execute(text("SELECT req_no, answer FROM public.pool_chat_log WHERE run_id = :r ORDER BY req_no"), {"r": run_id}).all()
    digest = hashlib.sha1("".join(f"{n}:{a};" for n, a in rows).encode()).hexdigest()[:16]
    return {"run_id": run_id, "rows": len(rows), "digest": digest}


@router.post("/bench")
def bench(variant: str, concurrency: int = Query(1, ge=1, le=100), requests: int = Query(20, ge=1, le=1000),
          wait_ms: int = Query(800, ge=0, le=10000), run_id: str = "bench"):
    """Do o phia backend (khong qua mang): ThreadPoolExecutor ban `requests` lan voi `concurrency` luong."""
    _check(variant)
    before = _mark(variant)
    t0 = time.perf_counter()
    if variant in ("hold", "release"):
        fn = lambda i: do_chat(variant, run_id, i, wait_ms)  # noqa: E731
    else:
        fn = lambda i: do_query(variant, i)  # noqa: E731
    with ThreadPoolExecutor(max_workers=concurrency) as ex:
        results = list(ex.map(fn, range(requests)))
    after = LABS[variant].stats.snapshot()
    delta = {k: after[k] - before[k] for k in ("new_connections", "checkouts", "checkins", "timeouts")}
    return {"variant": variant, "concurrency": concurrency, "requests": requests, "wall_ms": (time.perf_counter() - t0) * 1000,
            "results": results, "delta": delta, "max_held": after["max_held"], "config": CONFIG}


@router.get("/compare")
def compare(run_a: str, run_b: str):
    """So sanh ket qua nghiep vu giua hai lan chay (vd. hold vs release) theo tung req_no."""
    with main_engine.connect() as c:
        def load(r):
            return dict(c.execute(text("SELECT req_no, answer FROM public.pool_chat_log WHERE run_id = :r"), {"r": r}).all())
        a, b = load(run_a), load(run_b)
    common = a.keys() & b.keys()
    return {"rows_a": len(a), "rows_b": len(b), "common": len(common),
            "mismatched": sum(1 for k in common if a[k] != b[k]), "identical": a == b}
