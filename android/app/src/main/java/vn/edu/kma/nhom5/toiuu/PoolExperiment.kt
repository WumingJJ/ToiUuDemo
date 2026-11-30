package vn.edu.kma.nhom5.toiuu

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

private const val SEQ_N = 20
private const val CONC = 20
private const val CONC_N = 100
private const val CHAT_CONC = 40
private const val CHAT_N = 40
private const val WAIT_MS = 800

private const val A1 = "A1. NullPool vs QueuePool – tuần tự, từ app"
private const val A2 = "A2. NullPool vs QueuePool – đồng thời, từ app"
private const val A3 = "A3. NullPool vs QueuePool – tuần tự, đo ở backend"
private const val A4 = "A4. NullPool vs QueuePool – đồng thời, đo ở backend"
private const val B1 = "B1. Giữ vs trả kết nối khi chờ tác vụ ngoài – từ app"
private const val B2 = "B2. Giữ vs trả kết nối khi chờ tác vụ ngoài – đo ở backend"

private fun poolMetrics(sc: String, chat: Boolean = false) = buildList {
    add(MetricDef(sc, "Độ trễ request", "ms"))
    add(MetricDef(sc, "Chờ lấy kết nối", "ms"))
    add(MetricDef(sc, "Kết nối vật lý mới", "kết nối"))
    add(MetricDef(sc, "Lượt checkout", "lượt", null))
    add(MetricDef(sc, "Lượt check-in", "lượt", null))
    add(MetricDef(sc, "Kết nối bị giữ đồng thời (tối đa)", "kết nối", null))
    add(MetricDef(sc, "Số timeout lấy kết nối", "request"))
    if (chat) add(MetricDef(sc, "Dòng nghiệp vụ ghi được", "dòng", false))
}

class PoolExperiment : Experiment(
    "connection_pooling", "Connection pooling", "Pooling",
    "PostgreSQL local, cùng truy vấn, cùng tải. A: Trước = NullPool (mở kết nối vật lý theo lượt), Sau = QueuePool + pool_pre_ping. " +
        "B (đều QueuePool): Trước = giữ kết nối trong lúc chờ tác vụ ngoài $WAIT_MS ms (thay Gemini), Sau = xong phần DB thì trả kết nối rồi mới chờ.",
) {
    private var cfg = "đang lấy…"
    private val runIds = HashMap<Pair<Mode, Int>, String>()
    private val session = System.currentTimeMillis().toString(36)

    override val metrics = listOf(A1, A2, A3, A4).flatMap { poolMetrics(it) } + listOf(B1, B2).flatMap { poolMetrics(it, true) }

    init { cacheText = "Mỗi lần chạy: đóng toàn bộ kết nối của các biến thể (reset), rồi 1 lượt khởi động để làm nóng pool" }

    override fun configText() =
        "Pool backend: $cfg. A1/A3: $SEQ_N request tuần tự. A2/A4: $CONC_N request, đồng thời $CONC. " +
            "B: $CHAT_N request, đồng thời $CHAT_CONC, tác vụ ngoài cố định $WAIT_MS ms ở cả hai biến thể. " +
            "App: OkHttp dùng chung, tối đa 128 request song song. Backend: threadpool AnyIO 200 luồng; đo ở backend = ThreadPoolExecutor gọi trực tiếp hàm xử lý (không qua HTTP). " +
            "Đây là thử nghiệm PostgreSQL local, không TLS – không phải Supabase session pooler."

    private fun variant(mode: Mode, chat: Boolean) = when {
        chat -> if (mode == Mode.BASELINE) "hold" else "release"
        else -> if (mode == Mode.BASELINE) "null" else "queue"
    }

    override suspend fun prepare(modes: List<Mode>) {
        val c = Net.get("/api/pool/config").json()
        cfg = "pool_size=${c.getInt("pool_size")}, max_overflow=${c.getInt("max_overflow")}, pool_timeout=${c.getDouble("pool_timeout")} s, pool_pre_ping=${c.getBoolean("pool_pre_ping")}"
        for (v in listOf("null", "queue", "hold", "release")) Net.post("/api/pool/reset?variant=$v")
        runIds.clear()
    }

    private suspend fun stats(v: String) = Net.get("/api/pool/stats?variant=$v").json()

    private fun emitDelta(emit: Emit, sc: String, before: JSONObject, after: JSONObject) {
        fun d(k: String) = (after.getInt(k) - before.getInt(k)).toDouble()
        emit(sc, "Kết nối vật lý mới", d("new_connections"), "kết nối")
        emit(sc, "Lượt checkout", d("checkouts"), "lượt")
        emit(sc, "Lượt check-in", d("checkins"), "lượt")
        emit(sc, "Kết nối bị giữ đồng thời (tối đa)", after.getInt("max_held").toDouble(), "kết nối")
        emit(sc, "Số timeout lấy kết nối", d("timeouts"), "request")
    }

    /** Tai tu app: n request, dong thoi `conc`, moi request do do tre HTTP tren app. */
    private suspend fun fromApp(emit: Emit, sc: String, v: String, n: Int, conc: Int, path: (Int) -> String) {
        val before = Net.post("/api/pool/mark?variant=$v").json()
        val sem = Semaphore(conc)
        val results = coroutineScope {
            (0 until n).map { i -> async { sem.withPermit { Net.get(path(i), "pool") } } }.awaitAll()
        }
        val after = stats(v)
        for (r in results) {
            val js = r.json()
            if (r.ok) {
                emit(sc, "Độ trễ request", r.ms, "ms")
                emit(sc, "Chờ lấy kết nối", js.getDouble("wait_ms"), "ms")
            }
        }
        emitDelta(emit, sc, before, after)
    }

    private suspend fun fromBackend(emit: Emit, sc: String, v: String, n: Int, conc: Int, runId: String = "bench") {
        val js = Net.post("/api/pool/bench?variant=$v&concurrency=$conc&requests=$n&wait_ms=$WAIT_MS&run_id=$runId").json()
        val res = js.getJSONArray("results")
        for (i in 0 until res.length()) {
            val o = res.getJSONObject(i)
            if (o.getBoolean("ok")) {
                emit(sc, "Độ trễ request", o.getDouble("total_ms"), "ms")
                emit(sc, "Chờ lấy kết nối", o.getDouble("wait_ms"), "ms")
            }
        }
        val d = js.getJSONObject("delta")
        emit(sc, "Kết nối vật lý mới", d.getInt("new_connections").toDouble(), "kết nối")
        emit(sc, "Lượt checkout", d.getInt("checkouts").toDouble(), "lượt")
        emit(sc, "Lượt check-in", d.getInt("checkins").toDouble(), "lượt")
        emit(sc, "Kết nối bị giữ đồng thời (tối đa)", js.getInt("max_held").toDouble(), "kết nối")
        emit(sc, "Số timeout lấy kết nối", d.getInt("timeouts").toDouble(), "request")
    }

    private suspend fun rows(runId: String) = Net.get("/api/pool/chat_result?run_id=$runId").json().getInt("rows").toDouble()

    override suspend fun runOnce(mode: Mode, round: Int, warmup: Boolean, emit: Emit) {
        val v = variant(mode, false)
        fromApp(emit, A1, v, SEQ_N, 1) { "/api/pool/query?variant=$v&req=$it" }
        fromApp(emit, A2, v, CONC_N, CONC) { "/api/pool/query?variant=$v&req=$it" }
        fromBackend(emit, A3, v, SEQ_N, 1)
        fromBackend(emit, A4, v, CONC_N, CONC)

        val c = variant(mode, true)
        val appRun = "app_${session}_${c}_$round"
        fromApp(emit, B1, c, CHAT_N, CHAT_CONC) { "/api/pool/chat?variant=$c&run_id=$appRun&req=$it&wait_ms=$WAIT_MS" }
        emit(B1, "Dòng nghiệp vụ ghi được", rows(appRun), "dòng")
        val beRun = "be_${session}_${c}_$round"
        fromBackend(emit, B2, c, CHAT_N, CHAT_CONC, beRun)
        emit(B2, "Dòng nghiệp vụ ghi được", rows(beRun), "dòng")
        if (!warmup) runIds[mode to round] = appRun
    }

    override suspend fun finish(modes: List<Mode>) {
        if (modes.size < 2) {
            infoText = "Chạy “So sánh” để đối chiếu kết quả nghiệp vụ giữa hai biến thể B theo từng request."
            return
        }
        var same = 0; var total = 0; var mismatch = 0
        for (r in 1..Lab.rounds) {
            val a = runIds[Mode.BASELINE to r] ?: continue
            val b = runIds[Mode.OPTIMIZED to r] ?: continue
            val js = Net.get("/api/pool/compare?run_a=$a&run_b=$b").json()
            total += js.getInt("common")
            mismatch += js.getInt("mismatched")
            if (js.getBoolean("identical")) same++
        }
        infoText = "Kết quả nghiệp vụ B (từ app): $total cặp request cùng thành công ở hai biến thể, $mismatch cặp khác nhau. " +
            "Số lượt ghi đủ và giống hệt nhau: $same/${Lab.rounds} (lượt thiếu dòng là do timeout ở biến thể giữ kết nối)."
    }
}
