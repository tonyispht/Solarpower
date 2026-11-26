package io.github.tonyispht.solarpower

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun RootScreen(onStart: () -> Unit, onStop: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val view = LocalView.current
    SideEffect { view.keepScreenOn = Prefs.keepScreenOn.value }
    val labels = listOf("Live", "Charts", "Stats", "Sysfs", "Settings")
    val icons = listOf("⚡", "📈", "📊", "🔍", "⚙")
    Scaffold(
        containerColor = C.bg,
        bottomBar = {
            NavigationBar(containerColor = C.card) {
                labels.forEachIndexed { i, l ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(icons[i], fontSize = 18.sp) },
                        label = { Text(l, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = C.amber.copy(alpha = 0.25f),
                            selectedTextColor = C.amber,
                            unselectedTextColor = C.dim
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> LiveScreen()
                1 -> ChartsScreen()
                2 -> StatsScreen()
                3 -> SysfsScreen()
                else -> SettingsScreen(onStart, onStop)
            }
        }
    }
}

// ───────────────────────── LIVE ─────────────────────────

@Composable
fun LiveScreen() {
    val l by Monitor.live.collectAsState()
    val tick by Monitor.tick.collectAsState()
    val sess by Monitor.sessionWh.collectAsState()
    val today = remember(tick) { Monitor.today() }
    val spark = remember(tick) { Monitor.window(120, 120).map { if (it.inW.isNaN()) 0f else it.inW } }
    val rated = Prefs.ratedW.value
    val w = if (l.inW.isNaN()) 0f else l.inW

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("SOLAR INPUT", color = C.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (l.connected) Chip(if (l.status.isBlank()) "Connected" else l.status, C.green)
                else Chip("Not connected", C.red)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 40.dp), contentAlignment = Alignment.Center) {
                Gauge(w, rated, Modifier.fillMaxWidth())
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fmt(w, if (w < 10f) 2 else 1), color = C.amber, fontSize = 52.sp, fontWeight = FontWeight.Bold)
                    Text("watts", color = C.dim, fontSize = 14.sp)
                    if (rated > 0f) Text("${(w / rated * 100f).roundToInt()}% of ${fmt(rated, 0)} W panel", color = C.dim, fontSize = 12.sp)
                }
            }
            Spark(spark, C.amber, Modifier.fillMaxWidth().height(44.dp))
            Text("last 2 min  •  ${l.source}", color = C.dim, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }

        if (!l.connected) {
            Panel {
                Text("No input detected", color = C.red, fontWeight = FontWeight.SemiBold)
                Text(
                    "Plug the panel (through its USB-C charge controller) into the phone. " +
                        "If it is plugged in but this stays empty, open the Sysfs tab and pick the voltage/current files for your phone.",
                    color = C.dim, fontSize = 13.sp
                )
            }
        }

        TileRow {
            T("INPUT VOLTAGE", fmt(l.inV, 2) + " V", "VBUS", C.blue)
            T("INPUT CURRENT", fmt(l.inA, 2) + " A", if (l.inLimitA.isNaN()) "" else "limit ${fmt(l.inLimitA, 1)} A", C.purple)
        }
        TileRow {
            T("TO BATTERY", fmt(l.battW, 1) + " W", if (l.battW < 0f) "draining despite panel" else "net charge", if (l.battW < 0f) C.red else C.green)
            T("PHONE LOAD (EST)", fmt(l.loadW, 1) + " W", "input − battery", C.orange)
        }
        TileRow {
            T("BATTERY", fmt(l.level, 0) + " %", if (l.etaMin.isNaN()) "" else "full in ~${l.etaMin.roundToInt()} min", C.green)
            T("BATTERY TEMP", fmt(l.battTemp, 1) + " °C", "limit ${fmt(Prefs.tempLimit.value, 0)} °C", if (!l.battTemp.isNaN() && l.battTemp > Prefs.tempLimit.value) C.red else C.text)
        }
        TileRow {
            T("TODAY", fmt(today.wh, 1) + " Wh", "since midnight", C.amber)
            T("THIS SESSION", fmt(sess, 1) + " Wh", "since app start", C.amber)
        }
        TileRow {
            T("PEAK TODAY", fmt(today.peakW, 1) + " W")
            T("ALL-TIME PEAK", fmt(Prefs.allTimePeakW, 1) + " W")
        }

        Panel {
            H("Charger details")
            KV("Battery voltage", if (l.battV.isNaN()) "" else fmt(l.battV, 3) + " V")
            KV("Battery current", if (l.battA.isNaN()) "" else fmt(l.battA, 3) + " A")
            KV("Charge limit", if (l.battCurrentLimitA.isNaN()) "" else fmt(l.battCurrentLimitA, 2) + " A")
            KV("Charge type", l.chargeType)
            KV("Port type", l.realType)
            KV("USB type", l.usbType)
            KV("Type-C mode", l.typecMode)
            KV("PD active", l.pdActive)
            KV("Battery health", l.health)
            KV("Cycle count", l.cycles)
            KV("Full capacity", if (l.capacityMah.isNaN()) "" else fmt(l.capacityMah, 0) + " mAh")
            KV("USB node", l.usbNode)
            KV("Battery node", l.battNode)
            KV("Root", l.rootState)
        }
    }
}

// ───────────────────────── CHARTS ─────────────────────────

private fun List<Sample>.series(sel: (Sample) -> Float): List<Pair<Long, Float>> =
    mapNotNull { val v = sel(it); if (v.isNaN()) null else it.t to v }

@Composable
fun ChartsScreen() {
    val ranges = listOf("1m" to 60, "5m" to 300, "15m" to 900, "1h" to 3600, "6h" to 21600, "24h" to 86400)
    var sel by remember { mutableIntStateOf(1) }
    val tick by Monitor.tick.collectAsState()
    val data = remember(tick, sel) { Monitor.window(ranges[sel].second) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ranges.forEachIndexed { i, r ->
                FilterChip(selected = sel == i, onClick = { sel = i }, label = { Text(r.first) })
            }
        }
        Text("Touch and drag on a chart to read exact values.", color = C.dim, fontSize = 12.sp)
        LineChart("Solar power", "W", C.amber, data.series { it.inW }, 2)
        LineChart("Input voltage", "V", C.blue, data.series { it.inV }, 2, zeroBase = false)
        LineChart("Input current", "A", C.purple, data.series { it.inA }, 3)
        LineChart("Power into battery", "W", C.green, data.series { it.battW }, 2, zeroBase = false)
        LineChart("Battery level", "%", C.green, data.series { it.level }, 0, zeroBase = false)
        LineChart("Battery temperature", "°C", C.red, data.series { it.tempC }, 1, zeroBase = false)
    }
}

// ───────────────────────── STATS ─────────────────────────

@Composable
fun StatsScreen() {
    val ctx = LocalContext.current
    val tick by Monitor.tick.collectAsState()
    val days by Monitor.days.collectAsState()
    val events by Monitor.events.collectAsState()
    val today = remember(tick) { Monitor.today() }
    val day = remember(tick / 10) { Monitor.window(86400, 2000) }
    var confirm by remember { mutableStateOf(false) }

    val watts = day.map { if (it.inW.isNaN()) 0f else it.inW }
    val active = watts.filter { it > 0.5f }
    val avgActive = if (active.isEmpty()) Float.NaN else active.average().toFloat()
    val peak24 = watts.maxOrNull() ?: Float.NaN
    val minV = day.map { it.inV }.filter { !it.isNaN() && it > 1f }.minOrNull() ?: Float.NaN
    val maxV = day.map { it.inV }.filter { !it.isNaN() }.maxOrNull() ?: Float.NaN
    val life = Prefs.lifetimeWh
    val activePct = if (watts.isEmpty()) Float.NaN else active.size * 100f / watts.size

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TileRow {
            T("TODAY", fmt(today.wh, 1) + " Wh", "peak ${fmt(today.peakW, 1)} W", C.amber)
            T("LIFETIME", if (life >= 1000f) fmt(life / 1000f, 2) + " kWh" else fmt(life, 1) + " Wh", "all tracked days", C.green)
        }
        TileRow {
            T("AVG WHILE ACTIVE", fmt(avgActive, 2) + " W", "last 24 h", C.blue)
            T("PEAK 24 H", fmt(peak24, 1) + " W", "", C.orange)
        }
        TileRow {
            T("VOLTAGE RANGE", "${fmt(minV, 1)}–${fmt(maxV, 1)} V", "24 h; dips mean the phone out-drew the panel", C.purple)
            T("TIME PRODUCING", fmt(activePct, 0) + " %", "of the last 24 h", C.green)
        }
        Panel {
            H("Daily energy (Wh), last 14 days")
            DayBars(days)
        }
        Panel {
            H("Events")
            if (events.isEmpty()) Text("Nothing yet", color = C.dim, fontSize = 13.sp)
            events.take(25).forEach { Text(it, color = C.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val f = Monitor.logFile(ctx)
                    if (f.exists()) {
                        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                        val i = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        ctx.startActivity(Intent.createChooser(i, "Export solar log"))
                    } else Toast.makeText(ctx, "No log yet", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = C.amber, contentColor = Color.Black)
            ) { Text("Export CSV log") }
            OutlinedButton(onClick = { confirm = true }) { Text("Clear history", color = C.red) }
        }
        Text("CSV columns: time_ms, watts, volts, amps, batt_w, batt_v, batt_a, level, temp_c", color = C.dim, fontSize = 11.sp)
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear all history?") },
            text = { Text("Deletes the log, daily totals and peaks. This can't be undone.") },
            confirmButton = { TextButton(onClick = { Monitor.clearHistory(ctx); confirm = false }) { Text("Clear", color = C.red) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

// ───────────────────────── SYSFS EXPLORER ─────────────────────────

@Composable
fun SysfsScreen() {
    var rows by remember { mutableStateOf(listOf<Triple<String, String, String>>()) }
    var filter by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            rows = withContext(Dispatchers.IO) { PowerReader.dumpAll() }
            loaded = true
            delay(2000)
        }
    }

    val shown = rows.filter {
        filter.isBlank() || "${it.first}/${it.second}".contains(filter, true) || it.third.contains(filter, true)
    }
    val grouped = shown.groupBy { it.first }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Every power_supply value your phone exposes, refreshed every 2 s. Tap a row to use it as the input " +
                "voltage or current source. Plug the panel in and watch which values react.",
            color = C.dim, fontSize = 12.sp
        )
        if (Prefs.vPath.value.isNotEmpty() || Prefs.iPath.value.isNotEmpty()) {
            Text("Override V: ${Prefs.vPath.value.ifEmpty { "auto" }}\nOverride I: ${Prefs.iPath.value.ifEmpty { "auto" }}", color = C.amber, fontSize = 11.sp)
        }
        OutlinedTextField(
            value = filter, onValueChange = { filter = it }, singleLine = true,
            label = { Text("Filter (e.g. usb, current, voltage)") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        )
        if (loaded && rows.isEmpty()) {
            Text("Nothing readable. Enable root in Settings and grant su access, then reopen this tab.", color = C.red, fontSize = 13.sp)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            grouped.forEach { (supply, list) ->
                item { H(supply) }
                items(list) { r ->
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = r }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(r.second, color = C.dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        Text(r.third.take(40), color = C.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }

    picked?.let { r ->
        val path = "${PowerReader.BASE}/${r.first}/${r.second}"
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("${r.first}/${r.second}") },
            text = { Text("Current value: ${r.third}\n\nUse this file as the solar input source?") },
            confirmButton = {
                Column {
                    TextButton(onClick = { Prefs.vPath.set(path); picked = null }) { Text("Use as input VOLTAGE") }
                    TextButton(onClick = { Prefs.iPath.set(path); picked = null }) { Text("Use as input CURRENT") }
                    TextButton(onClick = { Prefs.vPath.set(""); Prefs.iPath.set(""); picked = null }) { Text("Clear both overrides") }
                }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text("Cancel") } }
        )
    }
}

// ───────────────────────── SETTINGS ─────────────────────────

@Composable
fun SwitchRow(label: String, sub: String = "", checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = C.text, fontSize = 14.sp)
            if (sub.isNotEmpty()) Text(sub, color = C.dim, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = C.text, fontSize = 14.sp)
        Slider(
            value = value, onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = C.amber, activeTrackColor = C.amber)
        )
    }
}

@Composable
fun ChoiceRow(label: String, options: List<Int>, selected: Int, suffix: String, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = C.text, fontSize = 14.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o ->
                FilterChip(selected = selected == o, onClick = { onPick(o) }, label = { Text("$o$suffix") })
            }
        }
    }
}

@Composable
fun SettingsScreen(onStart: () -> Unit, onStop: () -> Unit) {
    val running by Monitor.serviceRunning.collectAsState()
    val live by Monitor.live.collectAsState()
    val scope = rememberCoroutineScope()
    var rootResult by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Panel {
            H("Background monitoring")
            Text(if (running) "Running — keeps logging with the screen off." else "Stopped.", color = if (running) C.green else C.red, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onStart, colors = ButtonDefaults.buttonColors(containerColor = C.amber, contentColor = Color.Black)) { Text("Start") }
                OutlinedButton(onClick = onStop) { Text("Stop") }
            }
            SwitchRow("Keep CPU awake", "Needed for steady 1 s sampling with the screen off. Applies at next start.", Prefs.keepAwake.value) { Prefs.keepAwake.set(it) }
            SwitchRow("Keep screen on", "While this app is open", Prefs.keepScreenOn.value) { Prefs.keepScreenOn.set(it) }
        }

        Panel {
            H("Your solar panel")
            SliderRow("Rated power: ${fmt(Prefs.ratedW.value, 0)} W  (gauge maximum)", Prefs.ratedW.value, 1f..200f) { Prefs.ratedW.set(it.roundToInt().toFloat()) }
        }

        Panel {
            H("Sampling")
            ChoiceRow("Read every", listOf(1, 2, 5, 10), Prefs.intervalSec.value, " s") { Prefs.intervalSec.set(it) }
            ChoiceRow("Write to log every", listOf(1, 5, 15, 60), Prefs.logEverySec.value, " s") { Prefs.logEverySec.set(it) }
        }

        Panel {
            H("Root access")
            SwitchRow("Use root (su)", "Lets the app read charger files that Android hides from normal apps", Prefs.useRoot.value) { Prefs.useRoot.set(it) }
            Text("Status: ${live.rootState}", color = C.dim, fontSize = 12.sp)
            if (rootResult.isNotEmpty()) Text(rootResult, color = C.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { rootResult = withContext(Dispatchers.IO) { RootShell.test() } } }) { Text("Test root") }
                OutlinedButton(onClick = { scope.launch(Dispatchers.IO) { PowerReader.discover() } }) { Text("Re-detect sensors") }
            }
            if (Prefs.vPath.value.isNotEmpty() || Prefs.iPath.value.isNotEmpty()) {
                TextButton(onClick = { Prefs.vPath.set(""); Prefs.iPath.set("") }) { Text("Clear voltage/current overrides", color = C.amber) }
            }
        }

        Panel {
            H("Alerts")
            SwitchRow("Notifications", "Master switch for all alerts", Prefs.alertsOn.value) { Prefs.alertsOn.set(it) }
            SwitchRow("Connect / disconnect", "When the panel starts or stops feeding the phone", Prefs.alertConnect.value) { Prefs.alertConnect.set(it) }
            SliderRow("Low-power alert below ${fmt(Prefs.lowW.value, 1)} W (for 30 s)", Prefs.lowW.value, 0.5f..20f) { Prefs.lowW.set((it * 2f).roundToInt() / 2f) }
            SliderRow("Hot-battery alert above ${fmt(Prefs.tempLimit.value, 0)} °C", Prefs.tempLimit.value, 35f..55f) { Prefs.tempLimit.set(it.roundToInt().toFloat()) }
        }

        Panel {
            H("About the numbers")
            Text(
                "Power is VBUS voltage × charger input current as reported by the phone's charger chip, so it includes " +
                    "what the phone itself uses while charging. Accuracy depends on the chip (typically a few percent). " +
                    "If your phone doesn't expose a USB current file, the app falls back to battery charge power and says so on the Live tab.",
                color = C.dim, fontSize = 12.sp
            )
        }
    }
}
