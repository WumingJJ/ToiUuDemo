package vn.edu.kma.nhom5.toiuu

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp

private val SCENARIOS = listOf(
    "filter" to "Lọc + sắp xếp lịch sử tập (composite)",
    "partial" to "Lịch tập sắp tới (partial index)",
    "fk_lookup" to "Các set của 1 buổi (index FK bảng con)",
    "delete" to "Xóa 1 set có dữ liệu con (index FK, không gồm COMMIT)",
    "search" to "Tìm không dấu + xếp hạng (pg_trgm GIN)",
)

class IndexExperiment : Experiment(
    "chi_muc_csdl", "Chỉ mục CSDL & tìm kiếm", "Chỉ mục",
    "Hai bộ bảng cùng schema, cùng dữ liệu, cùng PK/UNIQUE/FK: bl (Trước) và opt (Sau, thêm composite, partial, index FK bảng con, trigram GIN). " +
        "Hai bên chạy cùng câu SQL, cùng chuẩn hóa vn_norm() và cùng thứ tự xếp hạng.",
) {
    private var plans by mutableStateOf("")
    private val digests = HashMap<Triple<Int, String, Mode>, String>()

    override val metrics = SCENARIOS.flatMap { (_, label) ->
        listOf(MetricDef(label, "Độ trễ SQL (đo ở backend)", "ms"), MetricDef(label, "Độ trễ HTTP (đo ở app)", "ms"), MetricDef(label, "Số dòng kết quả", "dòng", null))
    }

    init { cacheText = "Buffer cache PostgreSQL không xóa được giữa các lượt trên Windows → lượt khởi động riêng, các lượt đo là cache ấm" }

    override fun configText() =
        "PostgreSQL local. Mỗi lượt chạy 5 truy vấn với tham số theo số lượt (user, buổi tập, set, từ khóa có dấu/không dấu xen kẽ) – giống nhau ở hai bên. " +
            "Xóa: DELETE trong transaction riêng, đo xong ROLLBACK (dữ liệu như cũ cho lượt sau), thời gian KHÔNG gồm COMMIT. " +
            "Độ trễ SQL đo quanh lệnh execute + fetch trên backend; HTTP đo trọn vòng trên app."

    override suspend fun prepare(modes: List<Mode>) {
        digests.clear()
        val info = Net.get("/api/db/info").json()
        val t = info.getJSONObject("tables")
        val v = Net.get("/api/db/verify?rounds=10").json()
        val checks = v.getJSONArray("checks")
        val ok = (0 until checks.length()).count { checks.getJSONObject(it).getBoolean("same") }
        val pairs = v.getJSONArray("accent_pairs")
        val pOk = (0 until pairs.length()).count { pairs.getJSONObject(it).getBoolean("same") }
        infoText = "PostgreSQL ${info.getString("postgres")} • session_sets ${t.optInt("bl.session_sets")} dòng, foods ${t.optInt("bl.foods")} dòng mỗi bên. " +
            "Kiểm tra trước khi đo: $ok/${checks.length()} truy vấn trả cùng kết quả ở hai bên; $pOk/${pairs.length()} cặp có dấu/không dấu cho cùng kết quả."
    }

    override suspend fun runOnce(mode: Mode, round: Int, warmup: Boolean, emit: Emit) {
        val variant = if (mode == Mode.BASELINE) "baseline" else "optimized"
        for ((sc, label) in SCENARIOS) {
            val r = Net.get("/api/db/run?variant=$variant&scenario=$sc&round=$round", "db")
            check(r.ok) { "HTTP ${r.code}" }
            val js = r.json()
            emit(label, "Độ trễ SQL (đo ở backend)", js.getDouble("sql_ms"), "ms")
            emit(label, "Độ trễ HTTP (đo ở app)", r.ms, "ms")
            emit(label, "Số dòng kết quả", js.getInt("rows").toDouble(), "dòng")
            if (!warmup) digests[Triple(round, sc, mode)] = js.getString("digest")
        }
    }

    override suspend fun finish(modes: List<Mode>) {
        if (modes.size < 2) return
        val keys = digests.keys.filter { it.third == Mode.BASELINE }
        val same = keys.count { digests[it] == digests[Triple(it.first, it.second, Mode.OPTIMIZED)] }
        infoText += "\nĐối chiếu trong các lượt đo: $same/${keys.size} cặp Trước/Sau trả về cùng kết quả."
    }

    @Composable
    override fun Extra() {
        Column {
            OutlinedButton({
                Lab.aux("Lấy query plan (EXPLAIN ANALYZE, BUFFERS)…") {
                    val sb = StringBuilder()
                    for ((sc, _) in SCENARIOS) for (v in listOf("baseline", "optimized")) {
                        sb.append(Net.get("/api/db/explain?variant=$v&scenario=$sc&round=1").text()).append('\n')
                    }
                    plans = sb.toString()
                }
            }, enabled = !Lab.busy) { Text("Lượt chẩn đoán: xem query plan (lưu ở backend/plans/)") }
            if (plans.isNotEmpty()) {
                Text("Query plan (lượt chẩn đoán riêng, không tính vào thống kê):", fontSize = 12.sp)
                MonoBox(plans)
            }
        }
    }
}
