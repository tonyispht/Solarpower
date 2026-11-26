package io.github.tonyispht.solarpower

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

object C {
    val bg = Color(0xFF0B0E14)
    val card = Color(0xFF141A24)
    val amber = Color(0xFFFFB300)
    val orange = Color(0xFFFF7A00)
    val green = Color(0xFF4ADE80)
    val blue = Color(0xFF38BDF8)
    val red = Color(0xFFF87171)
    val purple = Color(0xFFC084FC)
    val text = Color(0xFFE6EAF2)
    val dim = Color(0xFF8A94A6)
}

@Composable
fun SolarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.amber, secondary = C.blue, background = C.bg, surface = C.card,
            onSurface = C.text, onBackground = C.text, surfaceVariant = C.card,
            onSurfaceVariant = C.dim, onPrimary = Color.Black
        ),
        content = content
    )
}

fun fmt(x: Float, d: Int = 1): String =
    if (x.isNaN()) "—" else String.format(Locale.US, "%.${d}f", x)

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(C.card, RoundedCornerShape(16.dp)).padding(14.dp),
        content = content
    )
}

@Composable
fun Tile(label: String, value: String, sub: String = "", color: Color = C.text, modifier: Modifier = Modifier) {
    Column(modifier.background(C.card, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(label, color = C.dim, fontSize = 11.sp)
        Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        if (sub.isNotEmpty()) Text(sub, color = C.dim, fontSize = 11.sp)
    }
}

@Composable
fun RowScope.T(label: String, value: String, sub: String = "", color: Color = C.text) =
    Tile(label, value, sub, color, Modifier.weight(1f))

@Composable
fun TileRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun H(text: String) {
    Text(text.uppercase(), color = C.amber, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
}

@Composable
fun KV(k: String, v: String) {
    if (v.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, color = C.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(v, color = C.text, fontSize = 13.sp)
    }
}

@Composable
fun Chip(text: String, color: Color) {
    Box(Modifier.background(color.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Gauge(value: Float, max: Float, modifier: Modifier = Modifier) {
    val frac by animateFloatAsState(
        targetValue = if (value.isNaN() || max <= 0f) 0f else (value / max).coerceIn(0f, 1f),
        label = "gauge"
    )
    val col = when {
        frac > 0.85f -> C.green
        frac > 0.4f -> C.amber
        else -> C.orange
    }
    Canvas(modifier.aspectRatio(1f)) {
        val stroke = size.minDimension * 0.08f
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = Color(0x22FFFFFF), startAngle = 150f, sweepAngle = 240f, useCenter = false,
            topLeft = Offset(inset, inset), size = arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
        if (frac > 0.003f) {
            drawArc(
                color = col, startAngle = 150f, sweepAngle = 240f * frac, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun Spark(pts: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (pts.size < 2) return@Canvas
        val mx = max(pts.maxOrNull() ?: 1f, 0.5f)
        val path = Path()
        pts.forEachIndexed { i, v ->
            val x = size.width * i / (pts.size - 1)
            val y = size.height * (1f - (v / mx).coerceIn(0f, 1f))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun LineChart(
    title: String,
    unit: String,
    color: Color,
    pts: List<Pair<Long, Float>>,
    decimals: Int = 2,
    zeroBase: Boolean = true,
) {
    val tm = rememberTextMeasurer()
    var scrubX by remember { mutableStateOf<Float?>(null) }
    var wPx by remember { mutableFloatStateOf(1f) }
    val padL = with(LocalDensity.current) { 40.dp.toPx() }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val vals = pts.map { it.second }
    val mn = vals.minOrNull() ?: Float.NaN
    val mx = vals.maxOrNull() ?: Float.NaN
    val av = if (vals.isEmpty()) Float.NaN else vals.average().toFloat()

    val cursor: Pair<Long, Float>? = scrubX?.let { sx ->
        if (pts.size < 2) null else {
            val frac = ((sx - padL) / (wPx - padL)).coerceIn(0f, 1f)
            val t0 = pts.first().first
            val t1 = pts.last().first
            val t = t0 + ((t1 - t0) * frac).toLong()
            pts.minByOrNull { abs(it.first - t) }
        }
    }

    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            val label = if (cursor != null)
                "${fmt(cursor.second, decimals)} $unit  ${timeFmt.format(Date(cursor.first))}"
            else
                "now ${fmt(vals.lastOrNull() ?: Float.NaN, decimals)}  avg ${fmt(av, decimals)}  max ${fmt(mx, decimals)} $unit"
            Text(label, color = color, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            Modifier.fillMaxWidth().height(140.dp)
                .onSizeChanged { wPx = it.width.toFloat() }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { scrubX = it.x },
                        onDragEnd = { scrubX = null },
                        onDragCancel = { scrubX = null },
                        onDrag = { change, _ -> change.consume(); scrubX = change.position.x }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onPress = { scrubX = it.x; tryAwaitRelease(); scrubX = null })
                }
        ) {
            val padB = 16.dp.toPx()
            val padT = 4.dp.toPx()
            val w = size.width - padL
            val h = size.height - padB - padT
            val labelStyle = TextStyle(color = C.dim, fontSize = 10.sp)
            if (pts.size < 2) {
                drawText(tm, "collecting data…", Offset(padL, h / 2f), labelStyle)
                return@Canvas
            }
            var lo = if (zeroBase) minOf(0f, mn) else mn
            var hi = mx
            if (hi - lo < 1e-3f) hi = lo + 1f
            val pad = (hi - lo) * 0.08f
            hi += pad
            if (!zeroBase) lo -= pad

            for (i in 0..3) {
                val y = padT + h * (i / 3f)
                val v = hi - (hi - lo) * i / 3f
                drawLine(Color(0x22FFFFFF), Offset(padL, y), Offset(size.width, y), 1f)
                drawText(tm, fmt(v, if (hi - lo < 5f) 2 else 1), Offset(0f, y - 6.dp.toPx()), labelStyle)
            }
            val t0 = pts.first().first
            val t1 = pts.last().first
            val span = max(1L, t1 - t0).toFloat()
            fun px(t: Long) = padL + w * (t - t0) / span
            fun py(v: Float) = padT + h * (1f - (v - lo) / (hi - lo))

            val line = Path()
            pts.forEachIndexed { i, p ->
                if (i == 0) line.moveTo(px(p.first), py(p.second)) else line.lineTo(px(p.first), py(p.second))
            }
            val fill = Path().apply {
                addPath(line)
                lineTo(px(t1), padT + h)
                lineTo(px(t0), padT + h)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), startY = padT, endY = padT + h))
            drawPath(line, color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))

            drawText(tm, timeFmt.format(Date(t0)), Offset(padL, size.height - padB + 2.dp.toPx()), labelStyle)
            drawText(tm, timeFmt.format(Date(t1)), Offset(size.width - 46.dp.toPx(), size.height - padB + 2.dp.toPx()), labelStyle)

            if (cursor != null) {
                val cx = px(cursor.first)
                drawLine(Color(0x66FFFFFF), Offset(cx, padT), Offset(cx, padT + h), 1.5f)
                drawCircle(color, 4.dp.toPx(), Offset(cx, py(cursor.second)))
            }
        }
    }
}

@Composable
fun DayBars(days: List<DayStat>) {
    val tm = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val style = TextStyle(color = C.dim, fontSize = 9.sp)
        if (days.isEmpty()) {
            drawText(tm, "no daily data yet", Offset(8f, size.height / 2f), style)
            return@Canvas
        }
        val mx = max(days.maxOf { it.wh }, 0.1f)
        val slot = size.width / days.size
        val barW = slot * 0.6f
        val usable = size.height - 34.dp.toPx()
        days.forEachIndexed { i, d ->
            val h = usable * d.wh / mx
            val x = slot * i + (slot - barW) / 2f
            val y = 16.dp.toPx() + usable - h
            drawRoundRect(C.amber, Offset(x, y), Size(barW, h), CornerRadius(4.dp.toPx()))
            drawText(tm, fmt(d.wh, 0), Offset(x, y - 12.dp.toPx()), style)
            drawText(tm, d.day.takeLast(5), Offset(x - 2.dp.toPx(), size.height - 14.dp.toPx()), style)
        }
    }
}
