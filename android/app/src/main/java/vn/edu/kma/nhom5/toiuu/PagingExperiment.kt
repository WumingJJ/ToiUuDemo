package vn.edu.kma.nhom5.toiuu

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import java.net.URLEncoder

private const val A = "A. Chỉ xem màn đầu"
private const val B = "B. Cuộn đến dòng 500"
private const val C = "C. Gõ tìm kiếm “pho bo” (6 lần gõ, cách 120 ms)"
private const val PAGE = 50
private const val TARGET_ROW = 500
private val TYPING = listOf("p", "ph", "pho", "pho ", "pho b", "pho bo")

data class Item(val id: Int, val name: String, val kcal: Int, val category: String)

/** Nguon du lieu cho danh sach. UI giong het nhau o hai che do; chi khac cach lay du lieu. */
class Feed(val mode: Mode, val key: Int) {
    val items = mutableStateListOf<Item>()
    var total by mutableIntStateOf(-1)
    var page by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)
    var query by mutableStateOf("")
    var shownQuery: String? = null
    var staleDropped = 0
    private var gen = 0
    private var debounce: Job? = null
    val listState = LazyListState()
    val firstContent = CompletableDeferred<Long>()

    private fun qs(q: String) = if (q.isBlank()) "" else "q=" + URLEncoder.encode(q, "UTF-8")
    private fun tag(q: String) = if (q.isBlank()) "list" else "search"

    private fun parse(a: JSONArray) = (0 until a.length()).map {
        val o = a.getJSONObject(it)
        Item(o.getInt("id"), o.getString("name"), o.getInt("kcal"), o.getString("category"))
    }

    suspend fun reload() {
        val g = ++gen
        val q = query
        loading = true
        if (mode == Mode.BASELINE) {
            // Truoc: lay toan bo trong 1 response, ap dung theo thu tu response ve (khong chong response cu)
            val list = parse(Net.get("/api/catalog/all?" + qs(q), tag(q)).array())
            items.clear(); items.addAll(list); total = list.size; page = 1
            shownQuery = q
        } else {
            val r = Net.get("/api/catalog/page?page=1&limit=$PAGE&" + qs(q), tag(q)).json()
            if (g != gen) { staleDropped++; return } // response cua tu khoa cu -> bo qua
            items.clear(); items.addAll(parse(r.getJSONArray("items"))); total = r.getInt("total"); page = 1
            shownQuery = q
        }
        loading = false
    }

    fun onQueryChange(text: String) {
        query = text
        if (mode == Mode.BASELINE) {
            Lab.scope.launch { reload() } // moi lan go -> 1 request
        } else {
            debounce?.cancel()
            debounce = Lab.scope.launch { delay(400); reload() } // debounce 400 ms, dat lai trang 1
        }
    }

    fun loadMore() {
        if (mode == Mode.BASELINE || loading || loadingMore || total < 0 || items.size >= total) return
        loadingMore = true
        val g = gen
        val next = page + 1
        val q = query
        Lab.scope.launch {
            try {
                val r = Net.get("/api/catalog/page?page=$next&limit=$PAGE&" + qs(q), tag(q)).json()
                if (g != gen) { staleDropped++; return@launch }
                items.addAll(parse(r.getJSONArray("items"))); total = r.getInt("total"); page = next
            } finally {
                if (g == gen) loadingMore = false
            }
        }
    }
}

/** Khoang cach (px) tu mep duoi viewport toi cuoi danh sach (uoc tinh phan chua dung bang chieu cao trung binh). */
fun remainingPx(s: LazyListState): Float {
    val info = s.layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return Float.MAX_VALUE
    val avg = info.visibleItemsInfo.map { it.size }.average()
    val below = (info.totalItemsCount - 1 - last.index) * avg
    return (last.offset + last.size - info.viewportEndOffset + below).toFloat()
}

class PagingExperiment : Experiment(
    "pagination", "Pagination", "Pagination",
    "10.000 bản ghi, sắp xếp ổn định theo id. Trước: /api/catalog/all trả toàn bộ. " +
        "Sau: Page{items, page, limit, total}, 50 dòng/trang (tối đa 100), tải trang kế khi còn cách đáy 400 dp, debounce tìm kiếm 400 ms.",
) {
    override val hasStage = true
    private var feed by mutableStateOf<Feed?>(null)
    private var seq = 0

    override val metrics = listOf(
        MetricDef(A, "Thời gian hiện nội dung đầu tiên", "ms"),
        MetricDef(A, "Dữ liệu tải", "KB"),
        MetricDef(A, "Số request", "request"),
        MetricDef(B, "Thời gian từ lúc vào đến dòng 500", "ms"),
        MetricDef(B, "Dữ liệu tải", "KB"),
        MetricDef(B, "Số request", "request"),
        MetricDef(B, "ID bị thiếu", "id"),
        MetricDef(B, "ID bị trùng", "id"),
        MetricDef(C, "Request tìm kiếm", "request"),
        MetricDef(C, "Response cũ bị bỏ qua", "response", null),
        MetricDef(C, "Kết quả cuối đúng từ khóa cuối", "1=đúng", false),
        MetricDef(C, "Dữ liệu tải khi tìm", "KB"),
    )

    init {
        cacheText = "Không cache – mỗi lượt tạo danh sách mới và tải lại từ đầu"
    }

    override fun configText() =
        "Dataset: 10.000 dòng public.catalog_items (seed cố định), ORDER BY id. Trang: limit=$PAGE. " +
            "B: cuộn tự động 900 px/khung hình đến khi dòng $TARGET_ROW hiện, kiểm tra ID 1..n không thiếu/trùng. " +
            "C: phát lại chuỗi gõ ${TYPING.joinToString(" → ") { "“$it”" }}; Trước không debounce, Sau debounce 400 ms + bỏ response cũ."

    @Composable
    override fun Stage() {
        val f = feed
        if (f == null) {
            Text("Bấm chạy để hiển thị danh sách", Modifier.padding(12.dp), color = Color.Gray)
            return
        }
        val threshold = with(LocalDensity.current) { 400.dp.toPx() }
        key(f.key) {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(f.query, { if (!Lab.busy) f.onQueryChange(it) }, singleLine = true,
                    label = { Text("Tìm món (${if (f.mode == Mode.OPTIMIZED) "debounce 400 ms" else "không debounce"})") },
                    modifier = Modifier.fillMaxWidth())
                Text("${f.mode.label} • đã tải ${f.items.size}/${if (f.total < 0) "?" else f.total} • trang ${f.page}", fontSize = 11.sp, color = Color.Gray)
                if (f.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(state = f.listState, modifier = Modifier.fillMaxSize()) {
                    items(f.items) { it ->
                        Column(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("#${it.id}  ${it.name}", fontSize = 13.sp, maxLines = 1)
                            Text("${it.category} • ${it.kcal} kcal", fontSize = 11.sp, color = Color.Gray)
                        }
                    }
                    if (f.loadingMore) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp)) }
                }
            }
            LaunchedEffect(Unit) {
                snapshotFlow { f.items.isNotEmpty() }.first { it }
                withFrameNanos { }
                f.firstContent.complete(nowNs())
            }
            LaunchedEffect(Unit) {
                snapshotFlow { remainingPx(f.listState) }.collect { if (it < threshold) f.loadMore() }
            }
        }
    }

    private suspend fun newFeed(mode: Mode): Feed {
        val f = Feed(mode, ++seq)
        feed = f
        Lab.scope.launch { f.reload() }
        return f
    }

    override suspend fun runOnce(mode: Mode, round: Int, warmup: Boolean, emit: Emit) {
        // A
        run {
            val w = Net.openWindow()
            val t0 = nowNs()
            val f = newFeed(mode)
            val t = withTimeout(30_000) { f.firstContent.await() }
            Net.quiesce(w)
            Net.closeWindow(w)
            emit(A, "Thời gian hiện nội dung đầu tiên", (t - t0) / 1e6, "ms")
            emit(A, "Dữ liệu tải", w.bytesDown / 1024.0, "KB")
            emit(A, "Số request", w.started.toDouble(), "request")
        }
        // B
        run {
            val w = Net.openWindow()
            val t0 = nowNs()
            val f = newFeed(mode)
            withTimeout(30_000) { f.firstContent.await() }
            withTimeout(60_000) {
                while ((f.listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) < TARGET_ROW - 1 || f.items.size < TARGET_ROW) {
                    f.listState.scrollBy(900f)
                    withFrameNanos { }
                }
            }
            val t = nowNs()
            Net.quiesce(w)
            Net.closeWindow(w)
            val ids = f.items.map { it.id }
            val maxId = ids.maxOrNull() ?: 0
            val set = ids.toSet()
            emit(B, "Thời gian từ lúc vào đến dòng 500", (t - t0) / 1e6, "ms")
            emit(B, "Dữ liệu tải", w.bytesDown / 1024.0, "KB")
            emit(B, "Số request", w.started.toDouble(), "request")
            emit(B, "ID bị thiếu", (1..maxId).count { it !in set }.toDouble(), "id")
            emit(B, "ID bị trùng", (ids.size - set.size).toDouble(), "id")
        }
        // C
        run {
            val f = newFeed(mode)
            withTimeout(30_000) { f.firstContent.await() }
            val w0 = Net.openWindow(); Net.quiesce(w0); Net.closeWindow(w0)
            val w = Net.openWindow()
            for (s in TYPING) {
                f.onQueryChange(s)
                delay(120)
            }
            delay(500)
            Net.quiesce(w, idleMs = 600, maxMs = 20_000)
            Net.closeWindow(w)
            val last = TYPING.last()
            emit(C, "Request tìm kiếm", w.tag("search").toDouble(), "request")
            emit(C, "Response cũ bị bỏ qua", f.staleDropped.toDouble(), "response")
            emit(C, "Kết quả cuối đúng từ khóa cuối", if (f.shownQuery == last) 1.0 else 0.0, "1=đúng")
            emit(C, "Dữ liệu tải khi tìm", w.bytesDown / 1024.0, "KB")
        }
    }
}
