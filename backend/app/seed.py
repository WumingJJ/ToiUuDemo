"""Seed co dinh: cung lenh -> cung du lieu (khong dung random() cua Postgres).

    uv run python -m app.seed            # tao lai toan bo bang + anh
    uv run python -m app.seed --no-media # chi du lieu
"""
import sys
import time
from pathlib import Path

from sqlalchemy import text

from app.db import engine

SQL = Path(__file__).resolve().parent.parent / "sql"

DISHES = ["Phở bò", "Phở gà", "Bún chả", "Bún bò Huế", "Bún riêu cua", "Cơm tấm sườn", "Cơm gà xối mỡ",
          "Bánh mì thịt", "Bánh mì trứng", "Bánh cuốn", "Gà nướng mật ong", "Gà luộc lá chanh", "Cá kho tộ",
          "Canh chua cá lóc", "Canh rau muống", "Rau muống xào tỏi", "Đậu phụ sốt cà chua", "Thịt kho trứng",
          "Bò lúc lắc", "Bò bít tết", "Chả giò", "Gỏi cuốn tôm thịt", "Mì Quảng", "Hủ tiếu Nam Vang", "Cháo gà",
          "Cháo lòng", "Xôi gà", "Xôi xéo", "Bánh xèo", "Nem nướng", "Sữa chua nếp cẩm", "Sữa đậu nành",
          "Chè đậu xanh", "Trứng ốp la", "Ức gà áp chảo", "Khoai lang luộc", "Yến mạch sữa chua", "Salad ức gà",
          "Tôm rang me", "Mực xào chua ngọt"]
STYLES = ["đặc biệt", "Hà Nội", "Sài Gòn", "Huế", "ít dầu", "không hành", "chay", "cay", "thập cẩm", "nhà làm",
          "phần nhỏ", "phần lớn", "ăn kiêng", "nướng than", "hấp", "truyền thống", "kiểu mới", "nhiều rau",
          "ít đường", "sốt me", "sốt tiêu", "gia đình", "công sở", "eat clean", "trộn"]
PLACES = ["Quán Bà Hai", "Quán Cô Ba", "Chú Tư", "Phố Cổ", "Bến Thành", "Hồ Tây", "Chợ Lớn", "Đà Lạt", "Hội An",
          "Ngã Tư Sở", "Cầu Giấy", "Thủ Đức", "Gò Vấp", "Hải Phòng", "Nha Trang", "Cần Thơ", "Vũng Tàu", "Ba Đình",
          "Hoàn Kiếm", "Đống Đa"]
CATEGORIES = ["Món nước", "Cơm", "Bánh", "Món mặn", "Rau củ", "Tráng miệng", "Đồ uống", "Ăn kiêng"]

# Ten mon: ghep theo cong thuc so hoc tren id -> xac dinh hoan toan
NAME_EXPR = """
  (CAST(:dishes AS text[]))[1 + (g * 7) % {nd}]
  || CASE WHEN g % 3 = 0 THEN '' ELSE ' ' || (CAST(:styles AS text[]))[1 + (g * 11) % {ns}] END
  || CASE WHEN g % 5 = 0 THEN ' – ' || (CAST(:places AS text[]))[1 + (g * 13) % {np}] ELSE '' END
""".format(nd=len(DISHES), ns=len(STYLES), np=len(PLACES))

SIZES = {"users": 5_000, "sessions": 300_000, "sets": 600_000, "records": 300_000, "feedback": 400_000,
         "foods": 200_000, "catalog": 10_000}


def _arrays():
    return {"dishes": DISHES, "styles": STYLES, "places": PLACES, "cats": CATEGORIES}


def seed_common(conn):
    conn.exec_driver_sql((SQL / "00_common.sql").read_text(encoding="utf-8"))
    conn.execute(text(f"""
        INSERT INTO public.catalog_items (id, name, category, kcal, protein_g, image_no, description)
        SELECT g, {NAME_EXPR}, (CAST(:cats AS text[]))[1 + g % 8], 60 + (g * 37) % 800, ((g * 17) % 400) / 10.0, 1 + (g - 1) % 60,
               'Khẩu phần chuẩn ' || (100 + (g * 7) % 300) || ' g. Thông tin dinh dưỡng tham khảo cho bản ghi số ' || g
               || ', dùng để minh họa kích thước dữ liệu khi tải danh sách.'
        FROM generate_series(1, :n) g"""), {**_arrays(), "n": SIZES["catalog"]})


def seed_index_schema(conn, s: str):
    conn.exec_driver_sql((SQL / "10_index_schema.sql").read_text(encoding="utf-8").replace("{s}", s))
    if s == "opt":  # sao chep y nguyen du lieu tu bl -> cung du lieu tuyet doi
        for t in ("users", "workout_sessions", "session_sets", "personal_records", "set_feedback"):
            conn.exec_driver_sql(f"INSERT INTO opt.{t} SELECT * FROM bl.{t} ORDER BY id")
        conn.exec_driver_sql("INSERT INTO opt.foods (id, name, kcal) SELECT id, name, kcal FROM bl.foods ORDER BY id")
        return
    n = SIZES
    conn.execute(text("INSERT INTO bl.users SELECT g, 'user' || g || '@demo.local', 'Người dùng ' || g FROM generate_series(1, :n) g"), {"n": n["users"]})
    conn.execute(text("""
        INSERT INTO bl.workout_sessions
        SELECT g, 1 + (g::bigint * 7919) % (:u - 1),
               CASE WHEN g % 10 = 0 THEN 'planned' WHEN g % 97 = 0 THEN 'skipped' WHEN g % 1009 = 0 THEN 'in_progress' ELSE 'completed' END,
               date '2024-01-01' + (g * 31) % 1000,
               CASE WHEN g % 10 = 0 THEN NULL ELSE timestamptz '2024-01-01 05:00+07' + ((g * 31) % 1000) * interval '1 day' + ((g * 13) % 900) * interval '1 minute' END,
               'Buổi tập ' || g
        FROM generate_series(1, :n) g"""), {"u": n["users"], "n": n["sessions"]})
    conn.execute(text("""
        INSERT INTO bl.session_sets
        SELECT g, 1 + ((g - 1) / 2) % :s, g % 50, 5 + g % 10, 10 + (g % 80)
        FROM generate_series(1, :n) g"""), {"s": n["sessions"], "n": n["sets"]})
    conn.execute(text("""
        INSERT INTO bl.personal_records
        SELECT g, 1 + (g * 31) % :u, CASE WHEN g % 5 = 0 THEN NULL ELSE 1 + (g::bigint * 48271) % :ns END,
               (ARRAY['max_weight','max_reps','est_1rm','max_volume'])[1 + g % 4], 20 + (g % 150)
        FROM generate_series(1, :n) g"""), {"u": n["users"], "ns": n["sets"], "n": n["records"]})
    conn.execute(text("""
        INSERT INTO bl.set_feedback
        SELECT g, CASE WHEN g % 4 = 0 THEN NULL ELSE 1 + (g::bigint * 16807) % :ns END, g % 101, 'AI chấm điểm rep ' || g
        FROM generate_series(1, :n) g"""), {"ns": n["sets"], "n": n["feedback"]})
    conn.execute(text(f"INSERT INTO bl.foods (id, name, kcal) SELECT g, {NAME_EXPR}, 60 + (g * 37) % 800 FROM generate_series(1, :n) g"),
                 {**_arrays(), "n": n["foods"]})


def seed(with_media: bool = True):
    t0 = time.perf_counter()
    with engine.begin() as conn:
        seed_common(conn)
        seed_index_schema(conn, "bl")
        seed_index_schema(conn, "opt")
        conn.exec_driver_sql((SQL / "20_index_opt.sql").read_text(encoding="utf-8"))
    # VACUUM ANALYZE ca hai ben nhu nhau (ngoai transaction)
    with engine.connect().execution_options(isolation_level="AUTOCOMMIT") as conn:
        conn.exec_driver_sql("VACUUM ANALYZE")
    media = None
    if with_media:
        from app.media_gen import generate
        media = generate()
    print({"seconds": round(time.perf_counter() - t0, 1), "sizes": SIZES, "media": media})


if __name__ == "__main__":
    seed(with_media="--no-media" not in sys.argv)
