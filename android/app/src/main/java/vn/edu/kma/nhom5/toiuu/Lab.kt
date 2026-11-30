package vn.edu.kma.nhom5.toiuu

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

enum class Mode(val label: String, val csv: String) {
    BASELINE("Trước tối ưu", "truoc"),
    OPTIMIZED("Sau tối ưu", "sau"),
}

data class Sample(
    val section: String, val mode: Mode, val round: Int, val warmup: Boolean,
    val scenario: String, val metric: String, val value: Double?, val unit: String, val error: String? = null,
)

/** Mot dong trong bang ket qua. lowerIsBetter=null: chi so mo ta (khong danh gia tot/xau). */
data class MetricDef(val scenario: String, val metric: String, val unit: String, val lowerIsBetter: Boolean? = true)

data class Agg(val median: Double, val p95: Double, val n: Int)

fun agg(values: List<Double>): Agg? {
    if (values.isEmpty()) return null
    val s = values.sorted()
    val med = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    val p95 = s[(ceil(0.95 * s.size).toInt() - 1).coerceIn(0, s.size - 1)] // nearest-rank
    return Agg(med, p95, s.size)
}

private val VI = Locale("vi", "VN")
fun fmt(v: Double): String = when {
    v == 0.0 -> "0"
    abs(v) >= 100 -> String.format(VI, "%,.0f", v)
    abs(v) >= 10 -> String.format(VI, "%.1f", v)
    else -> String.format(VI, "%.2f", v)
}

typealias Emit = (scenario: String, metric: String, value: Double?, unit: String) -> Unit

abstract class Experiment(val id: String, val title: String, val short: String, val description: String) {
    abstract val metrics: List<MetricDef>
    val samples = mutableStateListOf<Sample>()
    var cacheText by mutableStateOf("Không áp dụng")
    var infoText by mutableStateOf("")
    open val hasStage = false
    abstract fun configText(): String
    @Composable open fun Stage() {}
    @Composable open fun Extra() {}
    open suspend fun prepare(modes: List<Mode>) {}
    abstract suspend fun runOnce(mode: Mode, round: Int, warmup: Boolean, emit: Emit)
    open suspend fun finish(modes: List<Mode>) {}
}

object Lab {
    val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val mutex = Mutex()
    var status by mutableStateOf<String?>(null)
    var rounds by mutableIntStateOf(20)
    var lastExport by mutableStateOf<String?>(null)
    val busy get() = status != null

    val device: String
        get() {
            val emu = Build.HARDWARE.contains("ranchu") || Build.FINGERPRINT.contains("generic") || Build.PRODUCT.contains("sdk")
            return "${if (emu) "Android Emulator" else "Máy thật"} • ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.SUPPORTED_ABIS.firstOrNull()}"
        }

    /** Chay mot muc. Khoa toan cuc: chi mot lan do tai mot thoi diem. */
    fun start(exp: Experiment, modes: List<Mode>) {
        if (!mutex.tryLock()) return
        status = "${exp.short}: chuẩn bị…"
        scope.launch {
            try {
                exp.samples.removeAll { it.mode in modes }
                if (!guard(exp, modes.first(), "Chuẩn bị") { exp.prepare(modes) }) return@launch
                // Luot khoi dong (warm-up): ghi rieng, khong tinh vao thong ke
                for (m in modes) {
                    status = "${exp.short}: lượt khởi động – ${m.label}"
                    once(exp, m, 0, true)
                }
                val n = rounds
                for (r in 1..n) {
                    // Luan phien thu tu truoc/sau giua cac luot de giam thien lech
                    val order = if (r % 2 == 1) modes else modes.reversed()
                    for (m in order) {
                        status = "${exp.short}: lượt $r/$n – ${m.label}"
                        once(exp, m, r, false)
                    }
                }
                status = "${exp.short}: tổng hợp…"
                guard(exp, modes.first(), "Tổng hợp") { exp.finish(modes) }
            } finally {
                status = null
                mutex.unlock()
            }
        }
    }

    /** Tac vu phu (vd. lay query plan) cung dung khoa de khong lam nhieu phep do. */
    fun aux(label: String, block: suspend () -> Unit) {
        if (!mutex.tryLock()) return
        status = label
        scope.launch {
            try { block() } finally { status = null; mutex.unlock() }
        }
    }

    /** Loi o buoc chuan bi / tong hop: ghi thanh mau loi thay vi lam crash app. */
    private suspend fun guard(exp: Experiment, m: Mode, step: String, block: suspend () -> Unit): Boolean = try {
        block(); true
    } catch (c: CancellationException) {
        if (c is TimeoutCancellationException) { exp.samples += Sample(exp.id, m, 0, true, "*", "Lỗi", null, "", "$step: quá thời gian"); false } else throw c
    } catch (e: Throwable) {
        exp.samples += Sample(exp.id, m, 0, true, "*", "Lỗi", null, "", "$step: ${e.message ?: e.javaClass.simpleName}")
        exp.infoText = "Lỗi ở bước $step: ${e.message}"
        false
    }

    private suspend fun once(exp: Experiment, m: Mode, r: Int, w: Boolean) {
        try {
            exp.runOnce(m, r, w) { sc, me, v, u -> exp.samples += Sample(exp.id, m, r, w, sc, me, v, u) }
        } catch (t: TimeoutCancellationException) {
            exp.samples += Sample(exp.id, m, r, w, "*", "Lỗi", null, "", "Quá thời gian chờ: ${t.message}")
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            exp.samples += Sample(exp.id, m, r, w, "*", "Lỗi", null, "", e.message ?: e.javaClass.simpleName)
        }
    }

    fun exportCsv(ctx: Context, exps: List<Experiment>): String {
        val dir = File(ctx.getExternalFilesDir(null), "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = if (exps.size == 1) exps[0].id else "tatca"
        val f = File(dir, "toiuu_${name}_$stamp.csv")
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        f.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("\uFEFF")
            w.write("muc,che_do,lan_do,warmup,kich_ban,chi_so,gia_tri,don_vi,loi,thiet_bi\n")
            for (e in exps) for (s in e.samples) {
                w.write(listOf(q(e.id), s.mode.csv, s.round.toString(), if (s.warmup) "1" else "0", q(s.scenario), q(s.metric),
                    s.value?.let { String.format(Locale.US, "%.4f", it) } ?: "", q(s.unit), q(s.error ?: ""), q(device)).joinToString(",") + "\n")
            }
        }
        lastExport = f.absolutePath
        return f.absolutePath
    }
}
