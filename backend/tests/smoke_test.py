"""Kiem thu nhanh backend dang chay (khong can thu vien them).

    uv run python tests/smoke_test.py [http://127.0.0.1:8000]
"""
import json
import time
import sys
import urllib.error
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8000").rstrip("/")
failures = []
RUN = int(time.time())


def call(path, method="GET", expect=200):
    req = urllib.request.Request(BASE + path, method=method)
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            body, code = r.read(), r.status
    except urllib.error.HTTPError as e:
        body, code = e.read(), e.code
    if code != expect:
        raise AssertionError(f"{method} {path}: HTTP {code}, mong doi {expect}")
    return json.loads(body) if body[:1] in (b"{", b"[") else body


def check(name, cond, detail=""):
    print(("OK   " if cond else "FAIL ") + name + (f" – {detail}" if detail else ""))
    if not cond:
        failures.append(name)


h = call("/health")
c = h["counts"]
check("health ok", h["status"] == "ok", f"PostgreSQL {h['postgres']}")
check("seed: 10.000 ban ghi danh muc", c["catalog_items"] == 10_000)
check("seed: bl va opt cung so dong", c["bl_session_sets"] == c["opt_session_sets"] and c["bl_foods"] == c["opt_foods"])

full = call("/api/catalog/all")
check("baseline tra toan bo", len(full) == 10_000)
p1, p2 = call("/api/catalog/page"), call("/api/catalog/page?page=2")
check("Page{items,page,limit,total}", set(p1) == {"items", "page", "limit", "total"} and p1["limit"] == 50 and p1["total"] == 10_000)
ids = [i["id"] for i in p1["items"] + p2["items"]]
check("trang 1+2 khop baseline, khong trung", ids == [i["id"] for i in full[:100]] and len(set(ids)) == 100)
call("/api/catalog/page?limit=101", expect=422)
check("limit > 100 bi tu choi (422)", True)
last = call("/api/catalog/page?page=200")
check("trang cuoi", len(last["items"]) == 50 and call("/api/catalog/page?page=201")["items"] == [])
s1, s2 = call("/api/catalog/page?q=ph%E1%BB%9F%20b%C3%B2"), call("/api/catalog/page?q=pho%20bo")
check("tim co dau == khong dau", s1 == s2 and s1["total"] > 0, f"{s1['total']} ket qua")

imgs = call("/api/images")
t = sum(i["thumb_bytes"] for i in imgs["items"]) / len(imgs["items"]) / 1024
ic = sum(i["icon_bytes"] for i in imgs["items"]) / len(imgs["items"]) / 1024
check("anh: thumbnail > icon", t > 5 * ic, f"thumbnail TB {t:.1f} KB, icon TB {ic:.1f} KB")

v = call("/api/db/verify?rounds=10")
check("chi muc: hai ben cung ket qua", v["all_same"], f"{sum(x['same'] for x in v['checks'])}/{len(v['checks'])}")
check("tim kiem: cap co dau/khong dau cung ket qua", v["accent_all_same"])
for sc in ("filter", "partial", "fk_lookup", "delete", "search"):
    b = call(f"/api/db/run?variant=baseline&scenario={sc}&round=3")
    o = call(f"/api/db/run?variant=optimized&scenario={sc}&round=3")
    check(f"db {sc}: ket qua giong nhau", b["digest"] == o["digest"], f"SQL {b['sql_ms']:.2f} ms -> {o['sql_ms']:.2f} ms")
before = call("/api/db/run?variant=baseline&scenario=delete&round=0")["digest"]
after = call("/api/db/run?variant=baseline&scenario=delete&round=0")["digest"]
check("xoa set duoc rollback (lan sau van nhu cu)", before == after, before)

for vname in ("null", "queue", "hold", "release"):
    call(f"/api/pool/reset?variant={vname}", "POST")
n = call("/api/pool/bench?variant=null&concurrency=1&requests=10", "POST")
q = call("/api/pool/bench?variant=queue&concurrency=1&requests=10", "POST")
check("NullPool mo 1 ket noi moi moi request", n["delta"]["new_connections"] == 10)
check("QueuePool tai su dung ket noi", q["delta"]["new_connections"] <= 1, f"{q['delta']['new_connections']} ket noi moi")
hb = call(f"/api/pool/bench?variant=hold&concurrency=10&requests=10&wait_ms=200&run_id=smoke_hold_{RUN}", "POST")
rb = call(f"/api/pool/bench?variant=release&concurrency=10&requests=10&wait_ms=200&run_id=smoke_release_{RUN}", "POST")
cmp_ = call(f"/api/pool/compare?run_a=smoke_hold_{RUN}&run_b=smoke_release_{RUN}")
check("hold/release cung ket qua nghiep vu", cmp_["mismatched"] == 0 and cmp_["common"] > 0, json.dumps(cmp_))

print(f"\n{'TAT CA DAT' if not failures else 'CO LOI: ' + ', '.join(failures)}")
sys.exit(1 if failures else 0)
