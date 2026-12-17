package com.chargewatt.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // واجهة عربية من اليمين لليسار دائمًا
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) { Screen() }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ChargeRepository.acquire(this)
    }

    override fun onStop() {
        ChargeRepository.release()
        super.onStop()
    }
}

private fun f1(x: Double): String = String.format(Locale.US, "%.1f", x)
private fun f2(x: Double): String = String.format(Locale.US, "%.2f", x)

private fun levelColor(l: Level): Color = when (l) {
    Level.GOOD -> Color(0xFF1B5E20)
    Level.OK -> Color(0xFF7A5F00)
    Level.BAD -> Color(0xFF8E1B1B)
    Level.INFO -> Color(0xFF37474F)
}

@Composable
fun Screen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    val live by ChargeRepository.live.collectAsState()
    val recent by ChargeRepository.recent.collectAsState()
    val session by ChargeRepository.session.collectAsState()
    val recording by ChargeRepository.recording.collectAsState()

    var chargerText by remember { mutableStateOf(prefs.getString("charger", "") ?: "") }
    var phoneText by remember { mutableStateOf(prefs.getString("phone", "") ?: "") }
    var history by remember { mutableStateOf(ResultStore.load(ctx)) }
    var showSave by remember { mutableStateOf(false) }

    val startService = {
        ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java))
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { startService() }

    fun beginTest() {
        val needPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needPermission) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else startService()
    }

    fun endTest() {
        ctx.stopService(Intent(ctx, MonitorService::class.java))
    }

    val chargerW = chargerText.replace(',', '.').toDoubleOrNull()
    val phoneW = phoneText.replace(',', '.').toDoubleOrNull()
    val data = if (session.size >= 10) session else recent
    val diagnosis = Diagnoser.analyze(data, chargerW, phoneW)

    val shownW = recent.takeLast(3).map { it.powerW }.average().let { if (it.isNaN()) 0.0 else it }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("قياس واط الشحن", fontSize = 22.sp, fontWeight = FontWeight.Bold)

        // ---- القراءة الحية ----
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val s = live
                when {
                    s == null -> Text("جارٍ القراءة…")
                    !s.plugged -> Text("وصّل الشاحن لبدء القياس", fontSize = 18.sp)
                    !s.currentSupported -> Text("هذا الهاتف لا يعطي قراءة التيار", fontSize = 18.sp)
                    else -> {
                        Text(f1(shownW), fontSize = 64.sp, fontWeight = FontWeight.Bold)
                        Text("واط يدخل البطارية الآن")
                    }
                }
                if (s != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Metric("الفولت", "${f2(s.voltageV)} V")
                        Metric("التيار", "${s.currentMa.toInt()} mA")
                        Metric("البطارية", "${s.levelPercent}%")
                        Metric("الحرارة", "${f1(s.tempC)}°")
                    }
                    Text(
                        "المصدر: ${s.plugType.label}" +
                            if (s.plugged && !s.unitKnown) "  ·  جارٍ ضبط الوحدة تلقائيًا…" else "",
                        modifier = Modifier.padding(top = 10.dp),
                        fontSize = 13.sp
                    )
                }
            }
        }

        // ---- الرسم البياني ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("الواط خلال آخر 3 دقائق", fontSize = 14.sp)
                PowerChart(
                    recent.map { it.powerW },
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .padding(top = 8.dp)
                )
            }
        }

        // ---- بيانات الشاحن ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ليحكم التطبيق على الشاحن (اختياري)", fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = chargerText,
                        onValueChange = {
                            chargerText = it
                            prefs.edit().putString("charger", it).apply()
                        },
                        label = { Text("واط الشاحن") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = phoneText,
                        onValueChange = {
                            phoneText = it
                            prefs.edit().putString("phone", it).apply()
                        },
                        label = { Text("أقصى واط للهاتف") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // ---- الاختبار ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!recording) {
                    Button(onClick = { beginTest() }, modifier = Modifier.fillMaxWidth()) {
                        Text("ابدأ اختبارًا (يعمل والشاشة مطفأة)")
                    }
                    Text(
                        "الأفضل: بطارية بين 10% و50%، الشاشة مطفأة، دقيقتان على الأقل.",
                        fontSize = 12.sp
                    )
                } else {
                    val secs = if (session.size >= 2) (session.last().timeMs - session.first().timeMs) / 1000 else 0L
                    Text("الاختبار يعمل · المدة ${secs / 60}:${String.format(Locale.US, "%02d", secs % 60)}")
                    OutlinedButton(onClick = { endTest() }, modifier = Modifier.fillMaxWidth()) {
                        Text("أوقف الاختبار")
                    }
                }
            }
        }

        // ---- التشخيص ----
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = levelColor(diagnosis.level))
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(diagnosis.title, fontWeight = FontWeight.Bold)
                if (diagnosis.peakW > 0) {
                    Text("أقصى: ${f1(diagnosis.peakW)} W   ·   متوسط: ${f1(diagnosis.avgW)} W")
                }
                diagnosis.notes.forEach { Text("• $it", fontSize = 13.sp) }
                if (diagnosis.peakW > 0) {
                    OutlinedButton(onClick = { showSave = true }) { Text("احفظ هذه النتيجة للمقارنة") }
                }
            }
        }

        // ---- النتائج المحفوظة ----
        if (history.isNotEmpty()) {
            val best = history.maxOf { it.peakW }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("مقارنة الشواحن والكوابل", fontWeight = FontWeight.Bold)
                    history.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text((if (r.peakW == best) "⭐ " else "") + r.name)
                                Text(
                                    "أقصى ${f1(r.peakW)} W · متوسط ${f1(r.avgW)} W · " +
                                        DateFormat.getDateInstance(DateFormat.SHORT, Locale.US).format(Date(r.whenMs)),
                                    fontSize = 12.sp
                                )
                            }
                            TextButton(onClick = {
                                ResultStore.remove(ctx, r.whenMs)
                                history = ResultStore.load(ctx)
                            }) { Text("حذف") }
                        }
                    }
                }
            }
        }
    }

    if (showSave) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSave = false },
            title = { Text("اسم الشاحن والكابل") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text("مثال: شاحن 25W + كابل أبيض") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ResultStore.add(
                        ctx,
                        SavedResult(
                            name = name.ifBlank { "بدون اسم" },
                            peakW = diagnosis.peakW,
                            avgW = diagnosis.avgW,
                            whenMs = System.currentTimeMillis(),
                            chargerW = chargerW
                        )
                    )
                    history = ResultStore.load(ctx)
                    showSave = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showSave = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 12.sp)
    }
}

@Composable
private fun PowerChart(values: List<Double>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val maxV = max(5.0, ceil((values.maxOrNull() ?: 0.0) * 1.15))

    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            for (k in 0..3) {
                val y = size.height * k / 3f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            if (values.size >= 2) {
                val path = Path()
                values.forEachIndexed { idx, v ->
                    val x = size.width * idx / (values.size - 1)
                    val y = size.height - (v / maxV * size.height).toFloat()
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path,
                    lineColor,
                    style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
        Text(
            "${maxV.toInt()} W",
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp),
            fontSize = 11.sp
        )
    }
}
