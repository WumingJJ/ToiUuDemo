# Demo thực nghiệm – Tối ưu phần mềm di động (Nhóm 5)

App Android (Kotlin + Jetpack Compose) và backend FastAPI + SQLAlchemy + PostgreSQL local để trình diễn **Trước / Sau tối ưu** cho 5 kỹ thuật:

1. Lazy loading
2. Pagination
3. Nén ảnh
4. Connection pooling
5. Chỉ mục CSDL và tìm kiếm

Mọi số liệu trong app đều **đo trực tiếp** trên máy chạy demo. Không có số nào được gán cứng. Demo không cần tài khoản Gemini hay Supabase: tác vụ "gọi Gemini" được thay bằng một khoảng chờ cố định.

> **Vì sao không dùng lại BodifyUI?** BodifyUI là app Flutter, nhưng máy này chưa cài Flutter SDK và yêu cầu là app Android chạy trên Android Emulator. Vì vậy demo là project Kotlin/Compose mới. Kịch bản đo được dựng theo đúng các vấn đề đã phân tích trong slide, ví dụ dựng cả 4 tab giống `IndexedStack` của `MainTabView`, và giữ kết nối DB trong lúc chờ Gemini.

## Cấu trúc thư mục

```
ToiUuDemo/
├─ android/                 App Android (Gradle wrapper 8.14)
│  └─ app/src/
│     ├─ main/java/vn/edu/kma/nhom5/toiuu/
│     │   Net.kt              OkHttp dùng chung + cửa sổ đếm request/byte
│     │   Lab.kt              bộ chạy đo: khóa chạy đồng thời, warm-up, luân phiên, CSV
│     │   Ui.kt               màn chính, màn thực nghiệm, bảng kết quả
│     │   LazyExperiment.kt   PagingExperiment.kt   ImageExperiment.kt
│     │   PoolExperiment.kt   IndexExperiment.kt
│     └─ debug/             cấu hình HTTP chỉ cho bản debug (network_security_config)
├─ backend/                 FastAPI (uv, Python 3.14)
│  ├─ app/main.py           /health, mount /media
│  ├─ app/routers/          catalog.py (mục 1–2), media.py (mục 3), pool.py (mục 4), dbindex.py (mục 5)
│  ├─ app/seed.py           seed cố định; app/media_gen.py sinh bộ ảnh cố định
│  ├─ sql/                  00_common.sql, 10_index_schema.sql (bl/opt), 20_index_opt.sql (index tối ưu)
│  ├─ tests/smoke_test.py   kiểm thử API thật (23 kiểm tra)
│  └─ plans/                query plan EXPLAIN (ANALYZE, BUFFERS) do app/endpoint ghi ra
├─ scripts/                 start-db, stop-db, seed, start-backend, smoke-test, build-install, pull-csv (.ps1)
├─ docker-compose.yml       PostgreSQL 16 bằng Docker (phương án thay thế)
└─ ket_qua/                 CSV kéo về từ emulator
```

## Phiên bản công cụ thực tế (đã dùng để build và chạy ngày 30/11/2026)

| Thành phần | Phiên bản |
|---|---|
| Windows | Windows (máy của nhóm), Git Bash + PowerShell 5 |
| JDK | Oracle Java 17.0.12 |
| Gradle / Android Gradle Plugin | 8.14 / 8.7.2 |
| Kotlin / Compose BOM | 2.0.21 / 2024.10.01 (Material 3) |
| OkHttp / Coroutines | 4.12.0 / 1.9.0 |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 |
| Android Emulator | 36.5.11.0 |
| AVD | `Pixel_10`, Android 17 (API 37.1), image `google_apis_playstore_ps16k` x86_64 (trang nhớ 16 KB), RAM 2048 MB, 1080×2424, 420 dpi |
| Python / uv | 3.14.3 / 0.10.8 |
| FastAPI / Uvicorn / SQLAlchemy / psycopg / Pillow | 0.165.0 / 0.54.0 / 2.1.9 / 3.3.9 / 13.0.0 |
| PostgreSQL | 14.24 (binary đã cài ở `C:\Program Files\PostgreSQL\14`, cluster riêng trong `.pgdata`, cổng 55432) |
| Docker | **Không có trên máy này**. `docker-compose.yml` có sẵn nhưng **chưa chạy thử** |

Gói Python bị giới hạn ở bản phát hành trước ngày 22/11/2026 (`exclude-newer` trong `backend/pyproject.toml`).

## Chạy demo (PowerShell, tại thư mục `D:\clone\ToiUuDemo`)

```powershell
# 1) PostgreSQL. Có Docker thì script tự dùng docker compose.
#    Không có thì tạo cluster riêng .pgdata (cổng 55432, user/pass demo/demo) bằng binary PG14.
powershell -ExecutionPolicy Bypass -File scripts\start-db.ps1

# 2) Seed / reset dữ liệu (khoảng 1–1,5 phút; chạy lại bất cứ lúc nào để về trạng thái ban đầu)
powershell -ExecutionPolicy Bypass -File scripts\seed.ps1

# 3) Backend trên 0.0.0.0:8000. Để cửa sổ này mở.
powershell -ExecutionPolicy Bypass -File scripts\start-backend.ps1

# 4) Ở cửa sổ khác: kiểm tra health và kiểm thử API (dữ liệu hai chế độ khớp nhau)
Invoke-RestMethod http://127.0.0.1:8000/health
powershell -ExecutionPolicy Bypass -File scripts\smoke-test.ps1

# 5) Emulator: mở AVD Pixel_10 trong Android Studio (Device Manager) hoặc:
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd Pixel_10
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices     # phải thấy emulator-5554  device

# 6) Build + cài + mở app
powershell -ExecutionPolicy Bypass -File scripts\build-install.ps1
```

APK debug nằm ở `android\app\build\outputs\apk\debug\app-debug.apk`.

Sau khi seed lại, hãy khởi động lại backend. Danh sách set dùng cho phép đo xóa được cache khi backend khởi động. Dữ liệu seed cố định nên danh sách không đổi, nhưng nên làm cho chắc.

**Kết nối app ↔ backend:**
- App debug gọi `http://10.0.2.2:8000`. Trong emulator, `10.0.2.2` là loopback của máy host.
- HTTP thuần chỉ được phép ở bản debug: `android/app/src/debug/res/xml/network_security_config.xml` cho phép `10.0.2.2`, `127.0.0.1`, `localhost`.
- Bản release không có cấu hình này.
- Có thể đổi địa chỉ ở ô "Địa chỉ backend" trên màn chính. Ví dụ với máy thật: chạy `adb reverse tcp:8000 tcp:8000` rồi dùng `http://127.0.0.1:8000`.

**Dừng DB:** `powershell -ExecutionPolicy Bypass -File scripts\stop-db.ps1`.

## Bản chạy trên VPS (gửi APK cho bạn bè)

Backend và PostgreSQL đã được triển khai trên VPS, bạn bè **chỉ cần cài APK bản VPS**, không phải dựng gì.

- **Địa chỉ:** `https://toiuu-168-107-81-20.sslip.io` (HTTPS, chứng chỉ Let's Encrypt). Kiểm tra nhanh: mở `https://toiuu-168-107-81-20.sslip.io/health` trên trình duyệt.
- **APK:** `cd android; .\gradlew.bat assembleVps` → `android\app\build\outputs\apk\vps\app-vps.apk`. Package `vn.edu.kma.nhom5.toiuu.vps`, nên cài song song được với bản debug. Bản này không cho phép HTTP.
- **Cài trên điện thoại thật:** bật "Cài ứng dụng không rõ nguồn gốc" cho app dùng để mở file APK (Zalo, Files…), rồi mở file APK. APK được ký bằng debug key nên Play Protect có thể cảnh báo; chọn "Vẫn cài đặt".
- **Trên VPS** (Ubuntu 26.04 ARM, Oracle Cloud):
  - PostgreSQL 18 chỉ nghe ở `127.0.0.1:5432`. Mật khẩu DB ngẫu nhiên nằm trong `/etc/toiuu-demo.env` (quyền 600).
  - Service systemd `toiuu-demo` chạy uvicorn ở `127.0.0.1:8000`. Site nginx riêng là `/etc/nginx/sites-available/toiuu` (bản gốc ở `deploy/nginx-toiuu.conf`) và không dùng chung cấu hình với các site khác.
  - Cập nhật code: push lên GitHub rồi chạy trên VPS `sh ~/ToiUuDemo/deploy/deploy.sh`. Muốn tạo lại dữ liệu thì thêm `--seed` (khoảng 1–2 phút).
  - Xem log: `journalctl -u toiuu-demo -f`.
- **Lưu ý khi đo qua VPS:**
  - "Độ trễ HTTP (đo ở app)" và các thời gian tải đã **gồm độ trễ mạng Internet** từ điện thoại tới VPS, nên sẽ khác lúc chạy local. Muốn so sánh tác động của DB thì xem dòng "Độ trễ SQL (đo ở backend)" và các phép "đo ở backend" của mục 4.
  - Server dùng chung: **mỗi lúc chỉ một người nên bấm chạy**. Bộ đếm pool (mục 4) là của chung, và chạy đồng thời sẽ làm nhiễu số của nhau.
  - API để mở, không có mã truy cập: ai biết địa chỉ cũng gọi được, kể cả các API tạo tải cho DB. Nên tắt service sau buổi báo cáo: `sudo systemctl disable --now toiuu-demo`.

## Quy trình đo chung (áp dụng cho cả 5 mục)

- **Nút chạy:** mỗi mục có 3 nút.
  - "Chạy trước tối ưu" chỉ chạy baseline.
  - "Chạy sau tối ưu" chỉ chạy optimized.
  - "So sánh" chạy cả hai, **luân phiên thứ tự**: lượt lẻ chạy Trước→Sau, lượt chẵn chạy Sau→Trước.
- **Khóa chạy:** trong lúc đo, mọi nút chạy đều bị khóa (khóa toàn cục) và thanh trạng thái hiện "Đang chạy – …".
- **Số lượt:** "Đầy đủ – 20" (mặc định) hoặc "Nhanh – 3" để trình diễn. Trước các lượt đo luôn có **1 lượt khởi động (warm-up) mỗi bên**. Lượt này được ghi riêng (`warmup=1` trong CSV, chữ "W" trong mẫu thô) và không tính vào thống kê.
- **Đồng hồ:** `SystemClock.elapsedRealtimeNanos()` trên app và `time.perf_counter()` trên backend, đều là đồng hồ đơn điệu.
- **Bảng kết quả:** Chỉ số | Trước | Sau | Chênh lệch | Đơn vị.
  - Mỗi ô có median, dưới là p95 (nearest-rank) và số mẫu n.
  - Chênh lệch = Sau − Trước, kèm %. Màu xanh "tốt hơn", đỏ "kém hơn". Optimized chậm hơn thì app hiện đúng như vậy.
  - Chỉ số chưa đo hiện "Chưa đo".
- **Thẻ "Cấu hình tải":** hiện tải, trạng thái cache, số lượt đã đo mỗi bên, số mẫu warm-up, số lỗi mỗi bên và thiết bị.
- **Mẫu thô:** nút "Xem mẫu thô" mở danh sách mẫu (tối đa 400 mẫu cuối).
- **Xuất CSV:** dùng nút trong từng mục hoặc nút "Xuất CSV tất cả các mục" ở màn chính.
  - File nằm ở `/sdcard/Android/data/vn.edu.kma.nhom5.toiuu/files/exports/toiuu_<muc>_<thoigian>.csv` (UTF-8 có BOM, mở được bằng Excel).
  - Kéo về máy bằng `powershell -ExecutionPolicy Bypass -File scripts\pull-csv.ps1`, file sẽ nằm trong `ket_qua\exports\`.
  - Cột: `muc, che_do (truoc/sau), lan_do, warmup, kich_ban, chi_so, gia_tri, don_vi, loi, thiet_bi`.
- **Số liệu emulator:** Android Emulator chạy x86_64 trên máy host. Không suy ra pin hay tốc độ trên máy thật từ các số này. App ghi rõ thiết bị trong mọi bảng và trong CSV.

## 5 mục thực nghiệm

### 1. Lazy loading
- **Trước:** dựng cả 4 tab ngay khi vào (giống `IndexedStack`). Tab ẩn vẫn được compose, gọi API và tải ảnh.
- **Sau:** chỉ dựng tab đang mở. Tab khác chỉ dựng ở lần chọn đầu tiên, sau đó giữ trạng thái.
- **Tải mỗi tab:** 1 request JSON (`/api/lazy/tab/{n}`) và 6 ảnh thumbnail khoảng 75 KB. Mục này không dùng cache ảnh.
- **Kịch bản A – chỉ mở tab đầu:**
  - Thời gian đến nội dung tab đầu: tính trong tiến trình đang chạy, từ lúc vào màn đến khung hình đầu tiên có đủ dữ liệu và ảnh.
  - Số tab đã khởi tạo.
  - Số request tại thời điểm tab đầu hiện.
  - Request và KB **trong toàn cửa sổ đo**: từ lúc vào màn đến khi không còn request nào đang chạy và đã yên 400 ms (tối đa 10 s). Cửa sổ này gồm cả request vẫn chạy sau khi tab đầu đã hiện.
- **Kịch bản B – mở đủ 4 tab theo thứ tự 1→2→3→4:** độ trễ lần đầu mở từng tab (từ lúc bấm đến khung hình có nội dung), tổng request và tổng KB.
- **Cold start tiến trình (Macrobenchmark):** **chưa đo**, nên app hiện "Chưa đo".

### 2. Pagination
- **Dữ liệu:** 10.000 bản ghi `catalog_items`, `ORDER BY id`.
- **Trước:** `/api/catalog/all` trả toàn bộ dữ liệu trong 1 response.
- **Sau:** `/api/catalog/page` trả `Page{items, page, limit, total}`. `limit` mặc định 50, giới hạn tối đa 100 (gửi `limit=101` sẽ nhận 422).
- **UI:** dùng chung một danh sách (`LazyColumn`) cho cả hai chế độ.
  - Khi còn cách đáy **400 dp** thì tải trang kế (400 dp tương ứng 400 logical px của Flutter).
  - Cờ `loading` / `loadingMore` chặn request trùng. Việc tải dừng khi `items.size ≥ total`.
- **Tìm kiếm:** debounce 400 ms. Khi từ khóa đổi, danh sách quay về trang 1. Response của từ khóa cũ bị bỏ qua (dùng bộ đếm thế hệ).
- **Kịch bản A – chỉ xem màn đầu:** thời gian hiện nội dung đầu tiên, KB và số request.
- **Kịch bản B – cuộn đến dòng 500:** app tự cuộn 900 px mỗi khung hình. Đo thời gian, KB, số request, **số ID thiếu** và **số ID trùng**.
- **Kịch bản C – gõ tìm kiếm:** app phát lại chuỗi gõ "p", "ph", "pho", "pho ", "pho b", "pho bo", mỗi lần cách 120 ms. Đo số request tìm kiếm, số response cũ bị bỏ qua, kết quả cuối có đúng từ khóa cuối không (1 = đúng) và KB.

### 3. Nén ảnh
- **Bộ ảnh:** 60 ảnh nguồn 1600×1200 sinh bằng seed cố định. Từ mỗi ảnh nguồn tạo hai biến thể:
  - thumbnail JPEG 800×600 q80, trung bình khoảng **75,4 KB**;
  - icon WebP 256×256 q75, trung bình khoảng **8,3 KB**.
  - Mốc trên slide là khoảng 70 KB và 7 KB. App hiện số byte thực tế của từng ảnh.
- **Hiển thị:** cùng lưới 20 ảnh ở cỡ 56 dp. Cả hai chế độ đều giải mã nguyên kích thước file nhận được.
- **Cache:** cache đĩa riêng của demo, **tối đa 1.200 ảnh** (LRU theo số ảnh), key = biến thể + id ảnh (không dùng URL làm key).
- **Kịch bản A – cache lạnh:** xóa cache demo trước lượt, rồi đo thời gian tải và giải mã 20 ảnh, KB qua mạng, KB trung bình mỗi ảnh và RAM bitmap.
- **Kịch bản B – cache ấm:** mở lại ngay sau A. Hai chế độ có cùng trạng thái cache.
- **Kịch bản C – upload ảnh 4000×3000 (khoảng 3,5 MB):**
  - Trước gửi nguyên file JPEG.
  - Sau resize giữ tỷ lệ để cạnh dài ≤ 1.280 px, rồi nén WebP q80.
  - Đo thời gian resize và nén, KB upload, tổng thời gian đến khi server xác nhận (server giải mã thật bằng Pillow), và cạnh dài của ảnh server nhận được.
- **Xem trước chất lượng:** ở cuối màn, gồm ảnh #1 ở cỡ 56 dp và bản phóng to, ảnh upload gốc, và đúng ảnh WebP đã gửi lên server.

### 4. Connection pooling (thử nghiệm PostgreSQL local, không TLS)
- **Phần A:**
  - Trước dùng `NullPool`: mỗi lượt mở một kết nối vật lý mới.
  - Sau dùng `QueuePool(pool_size=5, max_overflow=5, pool_timeout=2 s, pool_pre_ping=True)`.
  - Tải tuần tự: 20 request. Tải đồng thời: 100 request, 20 cùng lúc.
- **Phần B:** cả hai biến thể đều dùng QueuePool.
  - Trước **giữ kết nối và transaction** trong lúc chờ tác vụ ngoài 800 ms (thay cho Gemini).
  - Sau đọc DB xong thì trả kết nối, chờ 800 ms, rồi mượn lại kết nối để ghi.
  - Tải: 40 request đồng thời.
  - Kết quả nghiệp vụ (bảng `pool_chat_log`) được đối chiếu theo từng request. Khi chạy "So sánh", app hiện số cặp khác nhau, và số này phải bằng 0.
- **Cách đếm:** dùng sự kiện SQLAlchemy `connect`, `checkout`, `checkin`.
  - Số kết nối vật lý mới.
  - Lượt checkout và check-in.
  - Số kết nối bị giữ đồng thời tối đa.
  - Thời gian chờ lấy kết nối.
  - Số timeout.
  - Độ trễ request.
- **Hai cách đo:** "từ app" là request HTTP thật từ emulator. "Đo ở backend" là `ThreadPoolExecutor` gọi trực tiếp hàm xử lý, không qua mạng.
- **Cấu hình khác:** threadpool AnyIO của backend được nâng lên 200 luồng. Mỗi biến thể có engine riêng nên bộ đếm độc lập. Trước khi chạy, các biến thể được reset (đóng hết kết nối), sau đó có 1 lượt warm-up.
- **Liên hệ BodifyBackend:** BodifyBackend dùng **Supabase session pooler** (`aws-0-<region>.pooler.supabase.com:5432`, IPv4, kèm `sslmode=require`). Engine của nó là `create_engine(url, pool_pre_ping=True, pool_recycle=300)` (xem `BodifyBackend/app/db/session.py` và `migrate/README.md`). Demo này **không** đi qua Supabase pooler hay TLS. Chi phí mở kết nối thật trên Supabase sẽ lớn hơn so với PostgreSQL local.

### 5. Chỉ mục CSDL và tìm kiếm
- **Hai bộ bảng:** schema `bl` (Trước) và `opt` (Sau) có cùng schema nghiệp vụ, cùng dữ liệu (`opt` được sao chép từ `bl`), cùng PK, UNIQUE, CHECK và FK.
  - Mỗi bên có users 5.000, workout_sessions 300.000, session_sets 600.000, personal_records 300.000, set_feedback 400.000 và foods 200.000 dòng.
- **Index chỉ có ở `opt`** (`sql/20_index_opt.sql`):
  - composite `(user_id, scheduled_date DESC, started_at DESC, id DESC)`;
  - partial `(user_id, scheduled_date, id) WHERE status = 'planned'`;
  - index FK phía bảng con: `session_sets(session_id)`, `personal_records(set_id) WHERE set_id IS NOT NULL`, `set_feedback(set_id) WHERE set_id IS NOT NULL`;
  - trigram GIN `foods(name_norm gin_trgm_ops)`.
- **5 truy vấn**, cùng câu SQL ở hai bên:
  - lọc và sắp xếp lịch sử tập;
  - lịch tập sắp tới;
  - các set của một buổi;
  - **xóa một set có dữ liệu con**: chạy trong transaction riêng, đo xong thì ROLLBACK nên mỗi lượt bắt đầu từ cùng dữ liệu. Thời gian **không gồm COMMIT**;
  - **tìm không dấu và xếp hạng**: `vn_norm()` (unaccent + lower) dùng chung cho cả hai bên. Kết quả xếp theo khớp đầu chuỗi trước, rồi tên ngắn, rồi tên, rồi id.
- **Từ khóa tìm kiếm:** các cặp có dấu và không dấu xen kẽ: "phở bò"/"pho bo", "gà nướng"/"ga nuong", …
- **Hai dòng độ trễ:** "Độ trễ SQL (đo ở backend)" và "Độ trễ HTTP (đo ở app)".
- **Kiểm tra trước khi đo:** `/api/db/verify` xác nhận 50/50 truy vấn trả cùng kết quả ở hai bên, và 8/8 cặp có dấu/không dấu cho cùng kết quả. Trong lúc "So sánh", app còn đối chiếu digest kết quả của từng cặp Trước/Sau.
- **Lượt chẩn đoán riêng:** nút "xem query plan" chạy `EXPLAIN (ANALYZE, BUFFERS)` cho 10 cặp và lưu vào `backend/plans/<variant>_<scenario>.txt`.
- **Cache:** không xóa được buffer cache của PostgreSQL và cache của hệ điều hành trên Windows. Lượt đầu là warm-up, các lượt đo đều ở trạng thái cache ấm.
- **Mốc trên slide:** 45–75 ms → khoảng 0,3 ms chỉ để tham khảo. Số trong app là số đo thực tế.

## Kịch bản trình diễn ngắn (chọn "Nhanh – 3", bấm "So sánh")

| Mục | Thao tác | Chỉ số cần chỉ ra | Cách đọc |
|---|---|---|---|
| 1 Lazy | Mở "1. Lazy loading" → So sánh (khoảng 1 phút). Trong lúc chạy, chỉ vào dòng "tab đã khởi tạo" ở vùng trình diễn | A: số tab khởi tạo 4 → 1; request 28 → 7; KB khoảng 1.825 → 456; thời gian đến nội dung tab đầu | Lazy giảm việc phải làm lúc mở màn. **Đánh đổi:** ở kịch bản B, độ trễ lần đầu mở tab 2–4 tăng (cột đỏ "kém hơn") vì tab chỉ tải khi được mở. Tổng request khi mở đủ 4 tab bằng nhau |
| 2 Pagination | Mở mục 2 → So sánh. Xem danh sách tự cuộn và ô tìm kiếm tự gõ | A: KB khoảng 2.848 → 14; B: ID thiếu/trùng = 0, số request 1 → 11 nhưng KB giảm mạnh; C: request tìm kiếm 6 → 1, "kết quả cuối đúng" = 1 | Phân trang đổi 1 response lớn lấy nhiều response nhỏ. Debounce gộp 6 lần gõ thành 1 request |
| 3 Nén ảnh | Mở mục 3 → So sánh. Cuộn xuống cuối xem ảnh preview | A: KB 20 ảnh, KB/ảnh, RAM bitmap; B: 0 KB qua mạng, 20 ảnh từ cache; C: KB upload, thời gian resize + nén (chi phí mới, màu đỏ) và tổng thời gian | Ảnh đúng kích thước giảm cả byte lẫn RAM. Nén trên máy tốn CPU nhưng tổng thời gian vẫn giảm vì upload nhỏ hơn nhiều |
| 4 Pooling | Mở mục 4 → So sánh (khoảng 1–1,5 phút) | A1–A4: số kết nối vật lý mới (bằng số request ↔ gần 0), thời gian chờ lấy kết nối; B1–B2: số timeout, số dòng ghi được (Trước thiếu dòng), độ trễ | Pool bỏ chi phí bắt tay kết nối. Giữ kết nối khi chờ tác vụ ngoài làm cạn pool (timeout). Trả kết nối sớm cho cùng kết quả nghiệp vụ (dòng thông tin "0 cặp khác nhau") |
| 5 Chỉ mục | Mở mục 5 → So sánh (khoảng 20 giây) → bấm "xem query plan" | SQL ms từng truy vấn; dòng thông tin "50/50 khớp, 8/8 cặp có dấu/không dấu" | Trong plan: `Seq Scan` / `Parallel Seq Scan` ↔ `Index Scan` / `Bitmap Index Scan`. Với phép xóa: thời gian "Trigger for constraint …" giảm mạnh. Tìm kiếm cải thiện ít hơn vì "pho bo" khớp tới 5.000 dòng, vẫn phải đọc và sắp xếp |

### Kết quả lần chạy thử trên máy này (30/11/2026, Pixel_10 API 37, chế độ "Nhanh – 3"; riêng Pagination 20 lượt)

Đây chỉ là số **tham khảo** để biết demo chạy đúng. Hãy chạy lại "Đầy đủ – 20" và lấy số từ CSV cho báo cáo.

- **Lazy:**
  - Thời gian đến nội dung tab đầu: 2.684 → 473 ms.
  - Request trong cửa sổ đo: 28 → 7. Dữ liệu: 1.825 → 456 KB.
  - Độ trễ mở tab 2/3/4 lần đầu: 48/102/84 → 331/365/365 ms (kém hơn, đúng với đánh đổi đã nêu).
- **Pagination:**
  - Nội dung đầu tiên: 1.431 → 109 ms. Dữ liệu: 2.848 → 14,1 KB.
  - Đến dòng 500: 4.046 → 2.858 ms, 2.848 → 156 KB, 1 → 11 request, 0 ID thiếu/trùng.
  - Tìm kiếm: 6 → 1 request.
- **Nén ảnh:**
  - 20 ảnh, cache lạnh: 1.510 → 166 KB, 2.582 → 477 ms, RAM bitmap 36,6 → 5,0 MB.
  - Upload: 3.507 → 151 KB, tổng thời gian 2.174 → 547 ms (đã gồm 400 ms nén trên máy).
- **Pooling:**
  - Tuần tự từ app: 55,5 → 11,0 ms/request, 20 → 0 kết nối vật lý mới mỗi lượt.
  - Phần B (backend): độ trễ 1.628 → khoảng 811 ms, timeout 10 → 0, số dòng ghi 30 → 40, 0 cặp kết quả khác nhau.
- **Chỉ mục (SQL):**
  - Lọc và sắp xếp: 53,8 → 1,68 ms.
  - Partial: 55,5 → 1,32 ms.
  - FK lookup: 53,4 → 1,46 ms.
  - Xóa set: 57,6 → 0,86 ms.
  - Tìm kiếm: 48,3 → 13,8 ms.
  - Các cặp Trước/Sau khớp kết quả 15/15.

## Giới hạn và những gì chưa đo

- **Cold start tiến trình (Macrobenchmark):** chưa có module Macrobenchmark, nên app hiện "Chưa đo".
- **Thiết bị:** mới chạy trên emulator, chưa đo trên máy thật. Không dùng số emulator để suy ra pin hay hiệu năng máy thật.
- **Byte tải:** chỉ tính phần body của response, không gồm header HTTP. Backend không bật gzip nên body chính là byte truyền thật.
- **Cache DB:** cache của hệ điều hành và PostgreSQL không xóa được giữa các lượt trên Windows. Lượt warm-up được tách riêng khỏi thống kê.
- **Docker:** `docker-compose.yml` có sẵn nhưng **chưa được xác minh**, vì máy này không có Docker. Demo đã chạy bằng PostgreSQL 14 cài sẵn.
- **Rời màn khi đang chạy:** nếu tắt màn hình hoặc chuyển app trong lúc mục 1–3 đang chạy thì Compose không vẽ khung hình. Lượt đó sẽ quá thời gian và được ghi thành lỗi trong cột "Số lỗi".
