package vn.edu.kma.nhom5.toiuu

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Dong ho don dieu (khong bi anh huong khi doi gio he thong). */
fun nowNs(): Long = SystemClock.elapsedRealtimeNanos()
fun msSince(t0: Long): Double = (nowNs() - t0) / 1e6

/** Cua so dem request: moi request bat dau/ket thuc trong luc cua so mo deu duoc cong vao. */
class Window(val openedNs: Long) {
    var started = 0
    var finished = 0
    var inflight = 0
    var bytesDown = 0L
    var bytesUp = 0L
    var lastEventNs = openedNs
    var closedNs = 0L
    val byTag = HashMap<String, Int>()
    fun tag(t: String) = byTag[t] ?: 0
}

class Resp(val code: Int, val body: ByteArray, val ms: Double) {
    val ok get() = code in 200..299
    fun text() = String(body, Charsets.UTF_8)
    fun json() = JSONObject(text())
    fun array() = JSONArray(text())
}

object Net {
    @Volatile var baseUrl: String = BuildConfig.BASE_URL
    private val lock = Any()
    private val windows = mutableListOf<Window>()

    // Client dung chung (keep-alive). Khong cau hinh HTTP cache -> moi byte deu di qua mang tru khi app tu cache.
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(64, 5, TimeUnit.MINUTES))
        .dispatcher(Dispatcher().apply { maxRequests = 128; maxRequestsPerHost = 128 })
        .build()

    fun openWindow(): Window = Window(nowNs()).also { synchronized(lock) { windows += it } }

    fun closeWindow(w: Window) = synchronized(lock) { w.closedNs = nowNs(); windows -= w }

    private fun onStart(tag: String, up: Long) = synchronized(lock) {
        val t = nowNs()
        windows.forEach { it.started++; it.inflight++; it.bytesUp += up; it.byTag[tag] = it.tag(tag) + 1; it.lastEventNs = t }
    }

    private fun onEnd(down: Long) = synchronized(lock) {
        val t = nowNs()
        windows.forEach { it.finished++; it.inflight--; it.bytesDown += down; it.lastEventNs = t }
    }

    fun url(path: String) = if (path.startsWith("http")) path else baseUrl.trimEnd('/') + path

    suspend fun call(method: String, path: String, body: ByteArray? = null, type: String = "application/octet-stream", tag: String = "api"): Resp =
        withContext(Dispatchers.IO) {
            val b = Request.Builder().url(url(path))
            if (method == "POST") b.post((body ?: ByteArray(0)).toRequestBody(type.toMediaType()))
            onStart(tag, body?.size?.toLong() ?: 0L)
            val t0 = nowNs()
            var down = 0L
            try {
                client.newCall(b.build()).execute().use { r ->
                    val bytes = r.body?.bytes() ?: ByteArray(0)
                    down = bytes.size.toLong()
                    Resp(r.code, bytes, msSince(t0))
                }
            } finally {
                onEnd(down)
            }
        }

    suspend fun get(path: String, tag: String = "api") = call("GET", path, tag = tag)
    suspend fun post(path: String, body: ByteArray? = null, type: String = "application/octet-stream", tag: String = "api") =
        call("POST", path, body, type, tag)

    /** Cho toi khi khong con request dang chay va da yen `idleMs`, toi da `maxMs`. Tra ve thoi diem ket thuc. */
    suspend fun quiesce(w: Window, idleMs: Long = 400, maxMs: Long = 10_000): Long {
        val t0 = nowNs()
        while (true) {
            val idle = synchronized(lock) { w.inflight == 0 && nowNs() - w.lastEventNs >= idleMs * 1_000_000 }
            if (idle || nowNs() - t0 > maxMs * 1_000_000) break
            delay(20)
        }
        return synchronized(lock) { w.lastEventNs }
    }
}
