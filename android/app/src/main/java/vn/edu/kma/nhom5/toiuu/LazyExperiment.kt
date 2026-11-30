package vn.edu.kma.nhom5.toiuu

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private val TAB_NAMES = listOf("Trang chủ", "Theo dõi", "AI Coach", "Hồ sơ")
private const val A = "A. Chỉ mở tab đầu"
private const val B = "B. Mở đủ 4 tab (1→2→3→4)"
private const val C = "C. Cold start tiến trình"

/** Mot lan dung app minh hoa 4 tab. */
class TabsRun(val mode: Mode, val key: Int, val window: Window) {
    val initialized = mutableStateListOf<Int>()
    val ready = List(4) { CompletableDeferred<Long>() }
    val shown = List(4) { CompletableDeferred<Long>() }
    var requestsAtFirstContent = -1
    var selected by mutableIntStateOf(0)
    val visited = mutableStateListOf(0)
    fun select(i: Int) {
        if (i !in visited) visited += i
        selected = i
    }
}

class LazyExperiment : Experiment(
    "lazy_loading", "Lazy loading", "Lazy loading",
    "App minh họa 4 tab. Trước: dựng và tải dữ liệu + ảnh của cả 4 tab ngay khi vào (giống IndexedStack). " +
        "Sau: chỉ dựng tab đang mở; tab khác chỉ tải ở lần mở đầu tiên rồi giữ trạng thái.",
) {
    override val hasStage = true
    private var current by mutableStateOf<TabsRun?>(null)
    private var seq = 0

    override val metrics = listOf(
        MetricDef(A, "Thời gian đến nội dung tab đầu", "ms"),
        MetricDef(A, "Số tab đã khởi tạo", "tab"),
        MetricDef(A, "Request đến lúc tab đầu hiện", "request"),
        MetricDef(A, "Request trong cửa sổ đo", "request"),
        MetricDef(A, "Dữ liệu tải trong cửa sổ đo", "KB"),
        MetricDef(A, "Độ dài cửa sổ đo", "ms", null),
        MetricDef(B, "Độ trễ mở tab 2 lần đầu", "ms"),
        MetricDef(B, "Độ trễ mở tab 3 lần đầu", "ms"),
        MetricDef(B, "Độ trễ mở tab 4 lần đầu", "ms"),
        MetricDef(B, "Tổng request khi mở đủ 4 tab", "request"),
        MetricDef(B, "Tổng dữ liệu khi mở đủ 4 tab", "KB"),
        MetricDef(C, "Cold start (Macrobenchmark)", "ms"),
    )

    init {
        cacheText = "Tắt – mỗi lượt tải lại dữ liệu và ảnh từ mạng (không dùng cache ảnh ở mục này)"
        infoText = "Cold start tiến trình chưa đo bằng Macrobenchmark → hiện “Chưa đo”. Chỉ số A đo từ lúc vào màn trong tiến trình đang chạy."
    }

    override fun configText() =
        "Mỗi tab: 1 request JSON (/api/lazy/tab/{n}, 12 dòng) + 6 ảnh thumbnail JPEG (~75 KB). " +
            "Cửa sổ đếm request: từ lúc vào màn đến khi không còn request đang chạy và yên 400 ms (tối đa 10 s) – gồm cả request còn chạy sau khi tab đầu đã hiện. " +
            "Kịch bản B: sau khi tab đầu hiện, lần lượt bấm tab 2→3→4, đo từ lúc bấm đến khung hình có nội dung."

    @Composable
    override fun Stage() {
        val run = current
        if (run == null) {
            Text("Bấm chạy để dựng app minh họa 4 tab", Modifier.padding(12.dp), color = Color.Gray)
            return
        }
        key(run.key) {
            Column(Modifier.fillMaxSize()) {
                Text("${run.mode.label} • tab đã khởi tạo: ${run.initialized.size}", fontSize = 11.sp, color = Color.Gray)
                TabRow(selectedTabIndex = run.selected) {
                    TAB_NAMES.forEachIndexed { i, n -> Tab(run.selected == i, { if (!Lab.busy) run.select(i) }, text = { Text(n, fontSize = 12.sp) }) }
                }
                Box(Modifier.fillMaxSize()) {
                    for (i in 0..3) {
                        // Truoc: dung ca 4 tab (an tab khong chon). Sau: chi dung tab da tung mo.
                        if (run.mode == Mode.BASELINE || i in run.visited) {
                            val vis = i == run.selected
                            Box(Modifier.fillMaxSize().zIndex(if (vis) 1f else 0f).alpha(if (vis) 1f else 0f)) { TabPage(run, i) }
                        }
                    }
                }
            }
            LaunchedEffect(run.selected) {
                val i = run.selected
                run.ready[i].await()
                withFrameNanos { }
                run.shown[i].complete(nowNs())
            }
        }
    }

    @Composable
    private fun TabPage(run: TabsRun, i: Int) {
        var data by remember { mutableStateOf<JSONObject?>(null) }
        val bitmaps = remember { mutableStateListOf<ImageBitmap?>(null, null, null, null, null, null) }
        LaunchedEffect(Unit) {
            if (i !in run.initialized) run.initialized += i
            val js = Net.get("/api/lazy/tab/$i", "data").json()
            data = js
            val imgs = js.getJSONArray("images")
            coroutineScope {
                (0 until imgs.length()).map { k ->
                    async {
                        val bytes = Net.get(imgs.getString(k), "img").body
                        bitmaps[k] = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                    }
                }.awaitAll()
            }
            withFrameNanos { }
            if (i == 0) run.requestsAtFirstContent = run.window.started
            run.ready[i].complete(nowNs())
        }
        val d = data ?: run { Text("Đang tải ${TAB_NAMES[i]}…", Modifier.padding(12.dp)); return }
        Column(Modifier.fillMaxSize().background(Color.White)) {
            Row(Modifier.padding(4.dp)) {
                bitmaps.forEach { b ->
                    Box(Modifier.padding(2.dp).size(48.dp).background(Color(0xFFE2E8F0))) {
                        if (b != null) Image(b, null, Modifier.size(48.dp), contentScale = ContentScale.Crop)
                    }
                }
            }
            val items = d.getJSONArray("items")
            LazyColumn {
                items((0 until items.length()).toList()) { k ->
                    val it = items.getJSONObject(k)
                    Text("${it.getInt("id")}. ${it.getString("name")} – ${it.getInt("kcal")} kcal", Modifier.padding(6.dp), fontSize = 12.sp)
                }
            }
        }
    }

    private suspend fun awaitT(d: CompletableDeferred<Long>) = withTimeout(30_000) { d.await() }

    override suspend fun runOnce(mode: Mode, round: Int, warmup: Boolean, emit: Emit) {
        // A. Chi mo tab dau
        run {
            val w = Net.openWindow()
            val t0 = nowNs()
            val r = TabsRun(mode, ++seq, w)
            current = r
            val tFirst = awaitT(r.ready[0])
            val end = Net.quiesce(w)
            Net.closeWindow(w)
            emit(A, "Thời gian đến nội dung tab đầu", (tFirst - t0) / 1e6, "ms")
            emit(A, "Số tab đã khởi tạo", r.initialized.size.toDouble(), "tab")
            emit(A, "Request đến lúc tab đầu hiện", r.requestsAtFirstContent.toDouble(), "request")
            emit(A, "Request trong cửa sổ đo", w.started.toDouble(), "request")
            emit(A, "Dữ liệu tải trong cửa sổ đo", w.bytesDown / 1024.0, "KB")
            emit(A, "Độ dài cửa sổ đo", (maxOf(end, tFirst) - t0) / 1e6, "ms")
        }
        // B. Mo du 4 tab theo cung thu tu
        run {
            val w = Net.openWindow()
            val r = TabsRun(mode, ++seq, w)
            current = r
            awaitT(r.ready[0])
            for (i in 1..3) {
                val tc = nowNs()
                r.select(i)
                val ts = awaitT(r.shown[i])
                emit(B, "Độ trễ mở tab ${i + 1} lần đầu", (ts - tc) / 1e6, "ms")
            }
            Net.quiesce(w)
            Net.closeWindow(w)
            emit(B, "Tổng request khi mở đủ 4 tab", w.started.toDouble(), "request")
            emit(B, "Tổng dữ liệu khi mở đủ 4 tab", w.bytesDown / 1024.0, "KB")
        }
    }
}
