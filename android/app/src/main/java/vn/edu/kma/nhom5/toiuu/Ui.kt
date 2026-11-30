package vn.edu.kma.nhom5.toiuu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val EXPERIMENTS: List<Experiment> by lazy {
    listOf(LazyExperiment(), PagingExperiment(), ImageExperiment(), PoolExperiment(), IndexExperiment())
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Images.init(this)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF1D4ED8))) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) { App() }
            }
        }
    }
}

@Composable
fun App() {
    var open by remember { mutableStateOf<Experiment?>(null) }
    val exp = open
    if (exp == null) Home { open = it } else {
        BackHandler(enabled = !Lab.busy) { open = null }
        SectionScreen(exp) { if (!Lab.busy) open = null }
    }
}

@Composable
fun Home(onOpen: (Experiment) -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var url by remember { mutableStateOf(Net.baseUrl) }
    var health by remember { mutableStateOf("Chưa kiểm tra") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Thực nghiệm tối ưu tải ứng dụng", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Nhóm 5 • Tối ưu phần mềm di động", color = Color.Gray)
        Text(Lab.device, fontSize = 12.sp, color = Color.Gray)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF1F5F9))) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it; Net.baseUrl = it.trim() }, label = { Text("Địa chỉ backend") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({
                        health = "Đang kiểm tra…"
                        scope.launch {
                            health = try {
                                val r = Net.get("/health")
                                "HTTP ${r.code} • ${fmt(r.ms)} ms • ${r.text().take(220)}"
                            } catch (e: Exception) { "Lỗi: ${e.message}" }
                        }
                    }) { Text("Kiểm tra /health") }
                }
                Text(health, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
        }
        RoundsPicker()
        EXPERIMENTS.forEachIndexed { i, e ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(e) }) {
                Column(Modifier.padding(14.dp)) {
                    Text("${i + 1}. ${e.title}", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text(e.description, fontSize = 13.sp, color = Color.DarkGray)
                    val n = e.samples.count { !it.warmup && it.error == null }
                    if (n > 0) Text("Đã có $n mẫu đo", fontSize = 12.sp, color = Color(0xFF15803D))
                }
            }
        }
        OutlinedButton({ Lab.exportCsv(ctx, EXPERIMENTS) }, enabled = !Lab.busy) { Text("Xuất CSV tất cả các mục") }
        Lab.lastExport?.let { Text("Đã xuất: $it", fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
        Text("Kết quả trên Android Emulator không dùng để suy ra pin hay tốc độ trên máy thật.", fontSize = 12.sp, color = Color.Gray)
    }
}

@Composable
fun RoundsPicker() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Số lượt mỗi bên:")
        FilterChip(Lab.rounds == 3, { if (!Lab.busy) Lab.rounds = 3 }, label = { Text("Nhanh – 3") })
        FilterChip(Lab.rounds == 20, { if (!Lab.busy) Lab.rounds = 20 }, label = { Text("Đầy đủ – 20") })
    }
}

@Composable
fun SectionScreen(exp: Experiment, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var showRaw by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack, enabled = !Lab.busy) { Text("← Quay lại") }
            Text(exp.title, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        }
        Text(exp.description, fontSize = 13.sp, color = Color.DarkGray)
        RoundsPicker()
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val idle = !Lab.busy
            Button({ Lab.start(exp, listOf(Mode.BASELINE)) }, enabled = idle) { Text("Chạy trước tối ưu", fontSize = 12.sp) }
            Button({ Lab.start(exp, listOf(Mode.OPTIMIZED)) }, enabled = idle) { Text("Chạy sau tối ưu", fontSize = 12.sp) }
        }
        Button({ Lab.start(exp, listOf(Mode.BASELINE, Mode.OPTIMIZED)) }, enabled = !Lab.busy, modifier = Modifier.fillMaxWidth()) {
            Text("So sánh (luân phiên trước/sau)")
        }
        Lab.status?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Đang chạy – $it", color = Color(0xFFB45309), fontSize = 13.sp)
            }
        }
        InfoCard(exp)
        if (exp.hasStage) {
            Text("Vùng trình diễn", fontWeight = FontWeight.SemiBold)
            Box(Modifier.fillMaxWidth().height(380.dp).border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp)).padding(4.dp)) { exp.Stage() }
        }
        ResultTable(exp)
        exp.Extra()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ showRaw = !showRaw }) { Text(if (showRaw) "Ẩn mẫu thô" else "Xem mẫu thô (${exp.samples.size})") }
            OutlinedButton({ Lab.exportCsv(ctx, listOf(exp)) }, enabled = !Lab.busy && exp.samples.isNotEmpty()) { Text("Xuất CSV") }
        }
        Lab.lastExport?.let { Text("CSV: $it", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
        if (showRaw) RawSamples(exp)
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
fun InfoCard(exp: Experiment) {
    val measured = exp.samples.filter { !it.warmup }
    val warm = exp.samples.count { it.warmup }
    val rounds = Mode.entries.associateWith { m -> measured.filter { it.mode == m }.map { it.round }.distinct().size }
    val errors = Mode.entries.associateWith { m -> exp.samples.count { it.mode == m && it.error != null } }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Cấu hình tải", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(exp.configText(), fontSize = 12.sp)
            Text("Trạng thái cache: ${exp.cacheText}", fontSize = 12.sp)
            Text("Số lần đo: Trước ${rounds[Mode.BASELINE]} lượt • Sau ${rounds[Mode.OPTIMIZED]} lượt (cài đặt ${Lab.rounds}/bên) • mẫu khởi động riêng: $warm", fontSize = 12.sp)
            Text("Số lỗi: Trước ${errors[Mode.BASELINE]} • Sau ${errors[Mode.OPTIMIZED]}", fontSize = 12.sp,
                color = if ((errors.values.sum()) > 0) Color(0xFFB91C1C) else Color.Unspecified)
            Text(Lab.device, fontSize = 11.sp, color = Color.Gray)
            if (exp.infoText.isNotBlank()) Text(exp.infoText, fontSize = 12.sp, color = Color(0xFF1E3A8A))
        }
    }
}

@Composable
fun ResultTable(exp: Experiment) {
    val measured = exp.samples.filter { !it.warmup && it.error == null && it.value != null }
    val cell = Modifier.padding(horizontal = 2.dp, vertical = 5.dp)
    val widths = listOf(108.dp, 68.dp, 68.dp, 78.dp, 42.dp)
    Text("Kết quả (median; dòng nhỏ: p95 • số mẫu)", fontWeight = FontWeight.SemiBold)
    Column(Modifier.horizontalScroll(rememberScrollState()).border(1.dp, Color(0xFFE2E8F0))) {
        Row(Modifier.background(Color(0xFF0F172A))) {
            listOf("Chỉ số", "Trước", "Sau", "Chênh lệch", "Đơn vị").forEachIndexed { i, h ->
                Text(h, cell.width(widths[i]), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
        var lastScenario = ""
        for (m in exp.metrics) {
            if (m.scenario != lastScenario) {
                lastScenario = m.scenario
                Text(m.scenario, cell.background(Color(0xFFE0E7FF)).width(widths.reduce { a, b -> a + b } + 20.dp),
                    fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
            val b = agg(measured.filter { it.mode == Mode.BASELINE && it.scenario == m.scenario && it.metric == m.metric }.map { it.value!! })
            val a = agg(measured.filter { it.mode == Mode.OPTIMIZED && it.scenario == m.scenario && it.metric == m.metric }.map { it.value!! })
            Row {
                Text(m.metric, cell.width(widths[0]), fontSize = 11.sp)
                AggCell(b, cell.width(widths[1]))
                AggCell(a, cell.width(widths[2]))
                DiffCell(b, a, m.lowerIsBetter, cell.width(widths[3]))
                Text(m.unit, cell.width(widths[4]), fontSize = 10.sp, color = Color.Gray)
            }
            HorizontalDivider(color = Color(0xFFF1F5F9))
        }
    }
}

@Composable
fun AggCell(a: Agg?, modifier: Modifier) {
    Column(modifier) {
        if (a == null) Text("Chưa đo", fontSize = 12.sp, color = Color.Gray)
        else {
            Text(fmt(a.median), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("p95 ${fmt(a.p95)}\nn=${a.n}", fontSize = 9.sp, color = Color.Gray)
        }
    }
}

@Composable
fun DiffCell(b: Agg?, a: Agg?, lowerIsBetter: Boolean?, modifier: Modifier) {
    if (b == null || a == null) { Text("—", modifier, fontSize = 12.sp, color = Color.Gray); return }
    val d = a.median - b.median
    val pct = if (b.median != 0.0) " (${if (d > 0) "+" else ""}${fmt(d / b.median * 100)}%)" else ""
    val color = when {
        lowerIsBetter == null || d == 0.0 -> Color.DarkGray
        (d < 0) == lowerIsBetter -> Color(0xFF15803D)
        else -> Color(0xFFB91C1C)
    }
    val verdict = when {
        lowerIsBetter == null || d == 0.0 -> ""
        (d < 0) == lowerIsBetter -> "tốt hơn"
        else -> "kém hơn"
    }
    Column(modifier) {
        Text("${if (d > 0) "+" else ""}${fmt(d)}$pct", fontSize = 11.sp, color = color, fontWeight = FontWeight.SemiBold)
        if (verdict.isNotEmpty()) Text(verdict, fontSize = 10.sp, color = color)
    }
}

@Composable
fun RawSamples(exp: Experiment) {
    val list = exp.samples.takeLast(400)
    Column(Modifier.fillMaxWidth().background(Color(0xFFF8FAFC)).padding(6.dp)) {
        Text("${exp.samples.size} mẫu (hiện tối đa 400 mẫu cuối). W = lượt khởi động", fontSize = 11.sp, color = Color.Gray)
        for (s in list) {
            Text("${s.mode.csv} #${s.round}${if (s.warmup) " W" else ""} | ${s.scenario} | ${s.metric} = ${s.value?.let { fmt(it) } ?: "-"} ${s.unit}${s.error?.let { " | LỖI: $it" } ?: ""}",
                fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
fun MonoBox(text: String) {
    Box(Modifier.fillMaxWidth().background(Color(0xFF0F172A), RoundedCornerShape(6.dp)).horizontalScroll(rememberScrollState()).padding(8.dp)) {
        Text(text, color = Color(0xFFE2E8F0), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}
