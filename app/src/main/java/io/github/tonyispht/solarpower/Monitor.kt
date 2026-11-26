package io.github.tonyispht.solarpower

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Sample(
    val t: Long,
    val inW: Float, val inV: Float, val inA: Float,
    val battW: Float, val battV: Float, val battA: Float,
    val level: Float, val tempC: Float,
)

data class DayStat(val day: String, val wh: Float, val peakW: Float)

object Monitor {
    val live = MutableStateFlow(Live())
    val tick = MutableStateFlow(0)
    val events = MutableStateFlow<List<String>>(emptyList())
    val days = MutableStateFlow<List<DayStat>>(emptyList())
    val serviceRunning = MutableStateFlow(false)
    val sessionWh = MutableStateFlow(0f)
    val sessionStart = System.currentTimeMillis()

    private val buf = ArrayList<Sample>()
    private val dayMap = LinkedHashMap<String, FloatArray>() // wh, peak
    private var inited = false
    private var lastT = 0L
    private var lastLogT = 0L
    private var lastSave = 0L
    private var wasConnected: Boolean? = null
    private var lowSince = 0L
    private var lowAlerted = false
    private var hotAlerted = false
    private var sessionAcc = 0.0

    private val dayFmt get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFmt get() = SimpleDateFormat("MMM d HH:mm", Locale.US)
    const val MAX_SAMPLES = 86400

    fun logFile(ctx: Context): File {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return File(dir, "solar_log.csv")
    }

    @Synchronized
    fun init(ctx: Context) {
        if (inited) return
        inited = true
        ensureChannels(ctx)
        // restore energy ledger
        Prefs.daysRaw.split(';').forEach { row ->
            val p = row.split(',')
            if (p.size == 3) dayMap[p[0]] = floatArrayOf(p[1].toFloatOrNull() ?: 0f, p[2].toFloatOrNull() ?: 0f)
        }
        publishDays()
        // restore last 24 h of samples from the CSV log
        try {
            val f = logFile(ctx)
            if (f.exists()) {
                if (f.length() > 15_000_000L) trimLog(f)
                val cutoff = System.currentTimeMillis() - 24L * 3600_000L
                f.useLines { lines ->
                    lines.forEach { l ->
                        val p = l.split(',')
                        if (p.size >= 9) {
                            val t = p[0].toLongOrNull() ?: return@forEach
                            if (t >= cutoff) {
                                fun fl(i: Int) = p[i].toFloatOrNull() ?: Float.NaN
                                buf.add(Sample(t, fl(1), fl(2), fl(3), fl(4), fl(5), fl(6), fl(7), fl(8)))
                            }
                        }
                    }
                }
                while (buf.size > MAX_SAMPLES) buf.removeAt(0)
            }
        } catch (_: Exception) {}
        addEvent("Monitor started")
    }

    private fun trimLog(f: File) {
        try {
            val cutoff = System.currentTimeMillis() - 48L * 3600_000L
            val keep = f.readLines().filter { (it.substringBefore(',').toLongOrNull() ?: 0L) >= cutoff }
            f.writeText(keep.joinToString("\n") + "\n")
        } catch (_: Exception) {}
    }

    private fun addEvent(text: String) {
        val line = timeFmt.format(Date()) + "  " + text
        events.value = (listOf(line) + events.value).take(60)
    }

    private fun publishDays() {
        days.value = dayMap.entries.map { DayStat(it.key, it.value[0], it.value[1]) }.takeLast(14)
    }

    fun sampleOnce(ctx: Context) {
        val now = System.currentTimeMillis()
        val l = PowerReader.read(ctx, now)
        live.value = l

        val inW = if (l.inW.isNaN()) 0f else l.inW
        val dt = if (lastT == 0L) 0.0 else ((now - lastT) / 1000.0).coerceAtMost(10.0)
        lastT = now

        // energy ledger
        val wh = inW * dt / 3600.0
        sessionAcc += wh
        sessionWh.value = sessionAcc.toFloat()
        val day = dayFmt.format(Date(now))
        val d = dayMap.getOrPut(day) { floatArrayOf(0f, 0f) }
        d[0] += wh.toFloat()
        if (inW > d[1]) d[1] = inW
        Prefs.lifetimeWh = Prefs.lifetimeWh + wh.toFloat()
        if (inW > Prefs.allTimePeakW) {
            if (Prefs.allTimePeakW > 0f && inW > 1f) addEvent("New all-time peak: ${"%.1f".format(inW)} W")
            Prefs.allTimePeakW = inW
        }
        while (dayMap.size > 60) dayMap.remove(dayMap.keys.first())

        val s = Sample(now, l.inW, l.inV, l.inA, l.battW, l.battV, l.battA, l.level, l.battTemp)
        synchronized(buf) {
            buf.add(s)
            if (buf.size > MAX_SAMPLES) buf.removeAt(0)
        }

        if (now - lastSave > 30_000) {
            lastSave = now
            Prefs.daysRaw = dayMap.entries.joinToString(";") { "${it.key},${"%.3f".format(Locale.US, it.value[0])},${"%.2f".format(Locale.US, it.value[1])}" }
            publishDays()
        }

        if (now - lastLogT >= Prefs.logEverySec.value * 1000L) {
            lastLogT = now
            try {
                fun f(x: Float) = if (x.isNaN()) "" else "%.3f".format(Locale.US, x)
                logFile(ctx).appendText("$now,${f(s.inW)},${f(s.inV)},${f(s.inA)},${f(s.battW)},${f(s.battV)},${f(s.battA)},${f(s.level)},${f(s.tempC)}\n")
            } catch (_: Exception) {}
        }

        checkAlerts(ctx, l, now)
        tick.value = tick.value + 1
    }

    private fun checkAlerts(ctx: Context, l: Live, now: Long) {
        val prev = wasConnected
        if (prev != null && prev != l.connected) {
            if (l.connected) {
                addEvent("Solar input connected")
                if (Prefs.alertsOn.value && Prefs.alertConnect.value) alert(ctx, 11, "Solar input connected", "Charging from the USB-C port")
            } else {
                addEvent("Solar input lost")
                if (Prefs.alertsOn.value && Prefs.alertConnect.value) alert(ctx, 11, "Solar input lost", "Nothing is feeding the USB-C port any more")
            }
            lowSince = 0L; lowAlerted = false
        }
        wasConnected = l.connected

        // low power while plugged in
        val w = l.inW
        if (l.connected && !w.isNaN() && w < Prefs.lowW.value) {
            if (lowSince == 0L) lowSince = now
            if (!lowAlerted && now - lowSince > 30_000) {
                lowAlerted = true
                addEvent("Power low: ${"%.1f".format(w)} W")
                if (Prefs.alertsOn.value) alert(ctx, 12, "Solar power low", "Only ${"%.1f".format(w)} W coming in")
            }
        } else if (!w.isNaN() && w > Prefs.lowW.value + 0.5f) {
            lowSince = 0L
            lowAlerted = false
        }

        // hot battery
        if (!l.battTemp.isNaN()) {
            if (l.battTemp > Prefs.tempLimit.value && !hotAlerted) {
                hotAlerted = true
                addEvent("Battery hot: ${"%.1f".format(l.battTemp)} °C")
                if (Prefs.alertsOn.value) alert(ctx, 13, "Battery getting hot", "${"%.1f".format(l.battTemp)} °C - give the phone some shade")
            } else if (l.battTemp < Prefs.tempLimit.value - 2f) {
                hotAlerted = false
            }
        }
    }

    /** Down-sampled window of samples covering the last [sec] seconds. */
    fun window(sec: Int, maxPts: Int = 300): List<Sample> {
        val cutoff = System.currentTimeMillis() - sec * 1000L
        val list: List<Sample> = synchronized(buf) { buf.filter { it.t >= cutoff } }
        if (list.size <= maxPts) return list
        val step = list.size.toDouble() / maxPts
        val out = ArrayList<Sample>(maxPts)
        for (i in 0 until maxPts) {
            val a = (i * step).toInt()
            val b = (((i + 1) * step).toInt()).coerceAtMost(list.size).coerceAtLeast(a + 1)
            val seg = list.subList(a, b)
            fun avg(sel: (Sample) -> Float): Float {
                val v = seg.map(sel).filter { !it.isNaN() }
                return if (v.isEmpty()) Float.NaN else v.average().toFloat()
            }
            out.add(Sample(seg[seg.size / 2].t, avg { it.inW }, avg { it.inV }, avg { it.inA },
                avg { it.battW }, avg { it.battV }, avg { it.battA }, avg { it.level }, avg { it.tempC }))
        }
        return out
    }

    fun today(): DayStat {
        val day = dayFmt.format(Date())
        val d = dayMap[day] ?: floatArrayOf(0f, 0f)
        return DayStat(day, d[0], d[1])
    }

    fun clearHistory(ctx: Context) {
        synchronized(buf) { buf.clear() }
        dayMap.clear()
        Prefs.daysRaw = ""
        Prefs.lifetimeWh = 0f
        Prefs.allTimePeakW = 0f
        sessionAcc = 0.0
        sessionWh.value = 0f
        try { logFile(ctx).delete() } catch (_: Exception) {}
        publishDays()
        events.value = emptyList()
        addEvent("History cleared")
        tick.value = tick.value + 1
    }

    // ---- notifications ----
    const val CH_LIVE = "live"
    const val CH_ALERT = "alerts"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_LIVE, "Live power", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Alerts", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun alert(ctx: Context, id: Int, title: String, text: String) {
        try {
            val n = NotificationCompat.Builder(ctx, CH_ALERT)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id, n)
        } catch (_: Exception) {}
    }
}
