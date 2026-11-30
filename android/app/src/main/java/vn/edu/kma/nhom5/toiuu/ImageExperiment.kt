package vn.edu.kma.nhom5.toiuu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Cache dia gioi han theo SO anh (LRU theo lastModified). Key theo id anh + bien the, khong theo URL. */
class DiskCountCache(private val dir: File, val maxEntries: Int) {
    init { dir.mkdirs() }
    private fun f(key: String) = File(dir, key)
    @Synchronized fun get(key: String): ByteArray? = f(key).takeIf { it.exists() }?.let { it.setLastModified(System.currentTimeMillis()); it.readBytes() }
    @Synchronized fun put(key: String, bytes: ByteArray) {
        f(key).writeBytes(bytes)
        val files = dir.listFiles() ?: return
        if (files.size > maxEntries) files.sortedBy { it.lastModified() }.take(files.size - maxEntries).forEach { it.delete() }
    }
    @Synchronized fun clear() { dir.listFiles()?.forEach { it.delete() } }
    fun count() = dir.listFiles()?.size ?: 0
    fun bytes() = dir.listFiles()?.sumOf { it.length() } ?: 0L
}

class Loaded(val bitmap: Bitmap?, val netBytes: Long, val fileBytes: Int, val fromCache: Boolean)

object Images {
    lateinit var cache: DiskCountCache
    lateinit var files: File
    fun init(ctx: Context) {
        cache = DiskCountCache(File(ctx.cacheDir, "demo_images"), 1200)
        files = ctx.filesDir
    }

    suspend fun load(key: String, url: String): Loaded {
        val hit = withContext(Dispatchers.IO) { cache.get(key) }
        val bytes = hit ?: Net.get(url, "img").body.also { b -> withContext(Dispatchers.IO) { cache.put(key, b) } }
        // Giai ma nguyen kich thuoc file nhan duoc (khong downsample) o ca hai che do
        val bmp = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
        return Loaded(bmp, if (hit == null) bytes.size.toLong() else 0L, bytes.size, hit != null)
    }
}

class ImgRun(val mode: Mode, val key: Int, val ids: List<Int>) {
    var done by mutableIntStateOf(0)
    var netBytes = 0L
    var fileBytes = 0L
    var hits = 0
    var bitmapBytes = 0L
    val ready = CompletableDeferred<Long>()
    val bitmaps = arrayOfNulls<ImageBitmap>(ids.size)
}

private const val A = "A. Danh sách 20 ảnh – cache lạnh"
private const val B = "B. Mở lại danh sách – cache ấm"
private const val C = "C. Upload ảnh chụp (4000×3000)"
private const val MAX_EDGE = 1280

class ImageExperiment : Experiment(
    "nen_anh", "Nén ảnh", "Nén ảnh",
    "Cùng bộ 60 ảnh nguồn, cùng lưới hiển thị 56 dp. Trước: tải thumbnail JPEG 800×600. Sau: tải icon WebP 256×256. " +
        "Upload: Trước gửi nguyên ảnh JPEG; Sau resize cạnh dài ≤ 1.280 px giữ tỷ lệ rồi nén WebP q80.",
) {
    override val hasStage = true
    private var current by mutableStateOf<ImgRun?>(null)
    private var seq = 0
    private var catalog: List<Triple<Int, Pair<String, Int>, Pair<String, Int>>> = emptyList() // id, thumb(url,bytes), icon(url,bytes)
    private var uploadSrc: File? = null
    private var previewOriginal by mutableStateOf<ImageBitmap?>(null)
    private var previewOptimized by mutableStateOf<ImageBitmap?>(null)
    private var previewInfo by mutableStateOf("")

    override val metrics = listOf(
        MetricDef(A, "Thời gian tải + giải mã 20 ảnh", "ms"),
        MetricDef(A, "Dữ liệu tải qua mạng", "KB"),
        MetricDef(A, "Trung bình mỗi ảnh", "KB"),
        MetricDef(A, "RAM bitmap sau giải mã", "MB"),
        MetricDef(B, "Thời gian mở lại 20 ảnh", "ms"),
        MetricDef(B, "Dữ liệu tải qua mạng", "KB"),
        MetricDef(B, "Ảnh lấy từ cache đĩa", "ảnh", false),
        MetricDef(C, "Thời gian resize + nén trên máy", "ms"),
        MetricDef(C, "Dữ liệu upload", "KB"),
        MetricDef(C, "Tổng thời gian đến khi server xác nhận", "ms"),
        MetricDef(C, "Cạnh dài ảnh server nhận", "px", null),
    )

    override fun configText() =
        "20 ảnh đầu của bộ 60 ảnh (seed cố định). Cache đĩa riêng của demo tối đa 1.200 ảnh, key = biến thể + id ảnh. " +
            "A xóa cache demo trước lượt (lạnh); B mở lại ngay sau A với cache đã có (ấm) – hai chế độ cùng trạng thái cache. " +
            "C: ảnh nguồn đã tải sẵn về máy (ngoài vùng đo), đo từ lúc bắt đầu xử lý đến khi server trả xác nhận."

    private fun refreshCacheText() {
        cacheText = "Cache đĩa demo: ${Images.cache.count()} ảnh, ${fmt(Images.cache.bytes() / 1024.0)} KB (tối đa ${Images.cache.maxEntries} ảnh)"
    }

    override suspend fun prepare(modes: List<Mode>) {
        val js = Net.get("/api/images").json()
        val arr = js.getJSONArray("items")
        catalog = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Triple(o.getInt("id"), o.getString("thumb") to o.getInt("thumb_bytes"), o.getString("icon") to o.getInt("icon_bytes"))
        }
        val avgT = catalog.map { it.second.second }.average() / 1024
        val avgI = catalog.map { it.third.second }.average() / 1024
        infoText = "Byte thực tế trên server (60 ảnh): thumbnail JPEG TB ${fmt(avgT)} KB • icon WebP TB ${fmt(avgI)} KB. Mốc slide: ~70 KB và ~7 KB."
        val f = File(Images.files, "upload_source.jpg")
        if (!f.exists() || f.length() != js.getLong("upload_source_bytes")) {
            f.writeBytes(Net.get(js.getString("upload_source"), "prep").body)
        }
        uploadSrc = f
        Net.post("/api/admin/clear-uploads")
        refreshCacheText()
    }

    @Composable
    override fun Stage() {
        val run = current
        if (run == null) {
            Text("Bấm chạy để hiển thị lưới 20 ảnh", Modifier.padding(12.dp), color = Color.Gray)
            return
        }
        key(run.key) {
            Column(Modifier.fillMaxSize()) {
                Text("${run.mode.label} • ${if (run.mode == Mode.BASELINE) "thumbnail JPEG" else "icon WebP"} • đã có ${run.done}/${run.ids.size}", fontSize = 11.sp, color = Color.Gray)
                run.ids.chunked(4).forEachIndexed { row, ids ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(2.dp)) {
                        ids.forEachIndexed { col, id -> Cell(run, row * 4 + col, id) }
                    }
                }
            }
            LaunchedEffect(Unit) {
                snapshotFlow { run.done }.first { it == run.ids.size }
                withFrameNanos { }
                run.ready.complete(nowNs())
            }
        }
    }

    @Composable
    private fun Cell(run: ImgRun, idx: Int, id: Int) {
        var bmp by remember { mutableStateOf<ImageBitmap?>(null) }
        var label by remember { mutableStateOf("…") }
        LaunchedEffect(Unit) {
            val (url, _) = if (run.mode == Mode.BASELINE) catalog[id - 1].second else catalog[id - 1].third
            val variant = if (run.mode == Mode.BASELINE) "thumb" else "icon"
            val r = Images.load("${variant}_$id", url)
            bmp = r.bitmap?.asImageBitmap()
            run.bitmaps[idx] = bmp
            run.netBytes += r.netBytes
            run.fileBytes += r.fileBytes
            run.bitmapBytes += r.bitmap?.allocationByteCount?.toLong() ?: 0
            if (r.fromCache) run.hits++
            label = "${fmt(r.fileBytes / 1024.0)} KB${if (r.fromCache) " ⚡" else ""}"
            run.done++
        }
        Column(Modifier.width(72.dp)) {
            Box(Modifier.size(56.dp).background(Color(0xFFE2E8F0))) {
                bmp?.let { Image(it, null, Modifier.size(56.dp), contentScale = ContentScale.Crop) }
            }
            Text(label, fontSize = 9.sp)
        }
    }

    private suspend fun showGrid(mode: Mode): Pair<ImgRun, Long> {
        val t0 = nowNs()
        val r = ImgRun(mode, ++seq, (1..20).toList())
        current = r
        val t = withTimeout(60_000) { r.ready.await() }
        return r to t - t0
    }

    override suspend fun runOnce(mode: Mode, round: Int, warmup: Boolean, emit: Emit) {
        withContext(Dispatchers.IO) { Images.cache.clear() }
        refreshCacheText()
        val (cold, tCold) = showGrid(mode)
        emit(A, "Thời gian tải + giải mã 20 ảnh", tCold / 1e6, "ms")
        emit(A, "Dữ liệu tải qua mạng", cold.netBytes / 1024.0, "KB")
        emit(A, "Trung bình mỗi ảnh", cold.fileBytes / 1024.0 / cold.ids.size, "KB")
        emit(A, "RAM bitmap sau giải mã", cold.bitmapBytes / 1048576.0, "MB")
        val (warm, tWarm) = showGrid(mode)
        emit(B, "Thời gian mở lại 20 ảnh", tWarm / 1e6, "ms")
        emit(B, "Dữ liệu tải qua mạng", warm.netBytes / 1024.0, "KB")
        emit(B, "Ảnh lấy từ cache đĩa", warm.hits.toDouble(), "ảnh")
        refreshCacheText()
        upload(mode, emit)
    }

    private suspend fun upload(mode: Mode, emit: Emit) {
        val src = uploadSrc ?: error("Chưa chuẩn bị ảnh nguồn")
        val t0 = nowNs()
        val body: ByteArray
        val type: String
        val procMs: Double
        if (mode == Mode.BASELINE) {
            body = withContext(Dispatchers.IO) { src.readBytes() }
            type = "image/jpeg"
            procMs = 0.0
        } else {
            val tp = nowNs()
            val (bytes, bmp) = withContext(Dispatchers.Default) { compress(src) }
            procMs = msSince(tp)
            body = bytes
            type = "image/webp"
            previewOptimized = bmp.asImageBitmap()
        }
        val r = Net.post("/api/upload", body, type, "upload")
        val total = msSince(t0)
        check(r.ok) { "Upload lỗi HTTP ${r.code}: ${r.text().take(120)}" }
        val js = r.json()
        emit(C, "Thời gian resize + nén trên máy", procMs, "ms")
        emit(C, "Dữ liệu upload", body.size / 1024.0, "KB")
        emit(C, "Tổng thời gian đến khi server xác nhận", total, "ms")
        emit(C, "Cạnh dài ảnh server nhận", max(js.getInt("width"), js.getInt("height")).toDouble(), "px")
        if (previewOriginal == null) {
            previewOriginal = withContext(Dispatchers.Default) {
                BitmapFactory.decodeFile(src.absolutePath, BitmapFactory.Options().apply { inSampleSize = 2 }).asImageBitmap()
            }
        }
        previewInfo = "Ảnh gốc: ${fmt(src.length() / 1024.0)} KB JPEG 4000×3000 • Ảnh sau: ${if (mode == Mode.OPTIMIZED) "${fmt(body.size / 1024.0)} KB WebP ${js.getInt("width")}×${js.getInt("height")}" else "(chạy chế độ Sau để tạo)"}"
    }

    /** Resize giu ty le de canh dai <= 1280 px roi nen WebP q80. */
    private fun compress(src: File): Pair<ByteArray, Bitmap> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.absolutePath, bounds)
        val long = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (long / (sample * 2) >= MAX_EDGE) sample *= 2
        val decoded = BitmapFactory.decodeFile(src.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        val scale = MAX_EDGE.toFloat() / max(decoded.width, decoded.height)
        val out = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true) else decoded
        if (out !== decoded) decoded.recycle()
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        val bos = ByteArrayOutputStream()
        out.compress(fmt, 80, bos)
        return bos.toByteArray() to out
    }

    @Composable
    override fun Extra() {
        val r = current
        Text("Xem trước chất lượng ảnh", fontSize = 15.sp)
        if (r != null && r.bitmaps.firstOrNull() != null) {
            Text("Ảnh #1 của lượt gần nhất (${r.mode.label}) ở cỡ hiển thị 56 dp và phóng to:", fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(r.bitmaps[0]!!, null, Modifier.size(56.dp), contentScale = ContentScale.Crop)
                Image(r.bitmaps[0]!!, null, Modifier.size(180.dp), contentScale = ContentScale.Crop)
            }
        }
        if (previewInfo.isNotEmpty()) Text(previewInfo, fontSize = 12.sp)
        previewOriginal?.let {
            Text("Ảnh upload gốc (thu nhỏ để hiển thị):", fontSize = 12.sp)
            Image(it, null, Modifier.fillMaxWidth().aspectRatio(4f / 3f))
        }
        previewOptimized?.let {
            Text("Ảnh upload sau nén (đúng ảnh đã gửi lên server):", fontSize = 12.sp)
            Image(it, null, Modifier.fillMaxWidth().aspectRatio(4f / 3f))
        }
    }
}
