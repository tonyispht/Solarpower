package io.github.tonyispht.solarpower

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File
import kotlin.math.abs

/** Persistent root shell: one `su` process, many cheap commands. */
object RootShell {
    private var p: Process? = null
    private var w: java.io.OutputStreamWriter? = null
    private var r: java.io.BufferedReader? = null

    @Volatile var state = "untested" // untested | granted | denied

    @Synchronized
    private fun ensure(): Boolean {
        val cur = p
        if (cur != null) {
            try {
                cur.exitValue()
                p = null
            } catch (_: IllegalThreadStateException) {
                return true
            }
        }
        return try {
            val pr = ProcessBuilder("su").redirectErrorStream(true).start()
            p = pr
            w = pr.outputStream.writer()
            r = pr.inputStream.bufferedReader()
            true
        } catch (e: Exception) {
            state = "denied"
            false
        }
    }

    @Synchronized
    fun exec(cmd: String): String? {
        if (!ensure()) return null
        return try {
            w!!.write("$cmd\necho __END__\n")
            w!!.flush()
            val sb = StringBuilder()
            while (true) {
                val line = r!!.readLine()
                if (line == null) {
                    p = null
                    state = "denied"
                    return null
                }
                if (line == "__END__") break
                sb.append(line).append('\n')
            }
            state = "granted"
            sb.toString()
        } catch (e: Exception) {
            try { p?.destroy() } catch (_: Exception) {}
            p = null
            state = "denied"
            null
        }
    }

    fun test(): String = exec("id")?.trim() ?: "su unavailable or denied"
}

data class Live(
    val ts: Long = 0,
    val connected: Boolean = false,
    val source: String = "waiting for first reading",
    val inW: Float = Float.NaN,
    val inV: Float = Float.NaN,
    val inA: Float = Float.NaN,
    val battW: Float = Float.NaN,
    val battV: Float = Float.NaN,
    val battA: Float = Float.NaN,
    val loadW: Float = Float.NaN,
    val level: Float = Float.NaN,
    val battTemp: Float = Float.NaN,
    val etaMin: Float = Float.NaN,
    val status: String = "",
    val chargeType: String = "",
    val usbType: String = "",
    val realType: String = "",
    val typecMode: String = "",
    val pdActive: String = "",
    val inLimitA: Float = Float.NaN,
    val battCurrentLimitA: Float = Float.NaN,
    val health: String = "",
    val cycles: String = "",
    val capacityMah: Float = Float.NaN,
    val usbNode: String = "",
    val battNode: String = "",
    val rootState: String = "untested",
)

object PowerReader {
    const val BASE = "/sys/class/power_supply"

    var supplies: List<String> = emptyList()
    var usbName: String? = null
    var battName: String? = null
    private val attrs = HashMap<String, Set<String>>()
    private var discoverTries = 0

    fun listDir(path: String): List<String> {
        try {
            File(path).list()?.let { if (it.isNotEmpty()) return it.sorted() }
        } catch (_: Exception) {}
        if (Prefs.useRoot.value) {
            RootShell.exec("ls '$path' 2>/dev/null")?.let { out ->
                return out.lines().map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        return emptyList()
    }

    fun readFiles(paths: List<String>): Map<String, String> {
        val out = HashMap<String, String>()
        val missing = ArrayList<String>()
        for (p in paths) {
            val v = try {
                File(p).bufferedReader().use { it.readLine() }
            } catch (_: Exception) { null }
            if (v != null) out[p] = v.trim() else missing.add(p)
        }
        if (missing.isNotEmpty() && Prefs.useRoot.value) {
            val script = "for f in " + missing.joinToString(" ") { "'$it'" } +
                "; do if [ -r \"\$f\" ]; then read -r v < \"\$f\" 2>/dev/null; echo \"\$f=\$v\"; fi; done"
            RootShell.exec(script)?.lineSequence()?.forEach { l ->
                val i = l.indexOf('=')
                if (i > 0) out[l.substring(0, i)] = l.substring(i + 1).trim()
            }
        }
        return out
    }

    fun discover() {
        discoverTries++
        supplies = listDir(BASE)
        attrs.clear()
        for (s in supplies) attrs[s] = listDir("$BASE/$s").toSet()
        val types = readFiles(supplies.map { "$BASE/$it/type" })
        fun typeOf(n: String) = types["$BASE/$n/type"] ?: ""
        battName = when {
            "battery" in supplies -> "battery"
            else -> supplies.firstOrNull { typeOf(it).equals("Battery", true) }
        }
        usbName = when {
            "usb" in supplies -> "usb"
            else -> supplies.firstOrNull { typeOf(it).startsWith("USB", true) }
        }
    }

    /** Full dump of every readable attribute, for the explorer screen. */
    fun dumpAll(): List<Triple<String, String, String>> {
        val rows = ArrayList<Triple<String, String, String>>()
        if (Prefs.useRoot.value) {
            val script = "for f in $BASE/*/*; do [ -f \"\$f\" ] || continue; case \"\$f\" in */uevent) continue;; esac; " +
                "read -r v < \"\$f\" 2>/dev/null; echo \"\$f=\$v\"; done"
            RootShell.exec(script)?.lineSequence()?.forEach { l ->
                val i = l.indexOf('=')
                if (i > 0) {
                    val path = l.substring(0, i)
                    val parts = path.removePrefix("$BASE/").split('/')
                    if (parts.size == 2) rows.add(Triple(parts[0], parts[1], l.substring(i + 1).trim()))
                }
            }
            if (rows.isNotEmpty()) return rows
        }
        for (s in listDir(BASE)) {
            for (a in listDir("$BASE/$s")) {
                if (a == "uevent") continue
                val f = File("$BASE/$s/$a")
                if (!f.isFile) continue
                val v = try { f.bufferedReader().use { it.readLine() } } catch (_: Exception) { null } ?: continue
                rows.add(Triple(s, a, v.trim()))
            }
        }
        return rows
    }

    fun toVolts(s: String?): Float {
        val x = s?.trim()?.toDoubleOrNull() ?: return Float.NaN
        val a = abs(x)
        return when {
            a >= 100000 -> x / 1e6
            a >= 100 -> x / 1e3
            else -> x
        }.toFloat()
    }

    fun toAmps(s: String?): Float {
        val x = s?.trim()?.toDoubleOrNull() ?: return Float.NaN
        return if (abs(x) >= 20000) (x / 1e6).toFloat() else (x / 1e3).toFloat()
    }

    private fun toTemp(s: String?): Float {
        val x = s?.trim()?.toFloatOrNull() ?: return Float.NaN
        return if (abs(x) > 200f) x / 10f else x
    }

    fun read(ctx: Context, now: Long): Live {
        if ((battName == null && usbName == null) && discoverTries < 5) discover()

        val u = usbName
        val b = battName
        val wantU = listOf(
            "voltage_now", "current_now", "online", "present", "type", "usb_type", "real_type",
            "pd_active", "typec_mode", "input_current_max", "input_current_limit", "current_max",
            "sdp_current_max", "pd_current_max"
        )
        val wantB = listOf(
            "voltage_now", "current_now", "capacity", "status", "temp", "health", "charge_type",
            "charge_counter", "charge_full", "charge_full_design", "cycle_count",
            "constant_charge_current_max", "constant_charge_current"
        )

        val paths = ArrayList<String>()
        if (u != null) wantU.filter { it in (attrs[u] ?: emptySet()) }.forEach { paths.add("$BASE/$u/$it") }
        if (b != null) wantB.filter { it in (attrs[b] ?: emptySet()) }.forEach { paths.add("$BASE/$b/$it") }
        val vOv = Prefs.vPath.value
        val iOv = Prefs.iPath.value
        if (vOv.isNotEmpty()) paths.add(vOv)
        if (iOv.isNotEmpty()) paths.add(iOv)
        val raw = readFiles(paths)
        fun U(k: String) = u?.let { raw["$BASE/$it/$k"] }
        fun B(k: String) = b?.let { raw["$BASE/$it/$k"] }

        // Android API fallbacks
        val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = bi?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val lvI = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scI = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val stI = bi?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ?: 0
        val vI = bi?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val tI = bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val bmCur = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)

        val status = B("status") ?: when (stI) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            else -> "Unknown"
        }

        val level = B("capacity")?.toFloatOrNull()
            ?: if (lvI >= 0 && scI > 0) lvI * 100f / scI else Float.NaN
        val battTemp = toTemp(B("temp")).let { if (it.isNaN() && tI != 0) tI / 10f else it }
        val battV = toVolts(B("voltage_now")).let { if (it.isNaN() && vI > 0) vI / 1000f else it }
        val battARaw = toAmps(B("current_now")).let { if (it.isNaN() && bmCur != Int.MIN_VALUE) toAmps(bmCur.toString()) else it }

        val charging = status.equals("Charging", true)
        val discharging = status.equals("Discharging", true)
        val battA = if (battARaw.isNaN()) Float.NaN else abs(battARaw)
        val battW = when {
            battV.isNaN() || battA.isNaN() -> Float.NaN
            charging -> battV * battA
            discharging -> -battV * battA
            else -> 0f
        }

        val online = U("online") == "1" || U("present") == "1" || plugged != 0
        val inV = (if (vOv.isNotEmpty()) toVolts(raw[vOv]) else toVolts(U("voltage_now")))
        val inA0 = (if (iOv.isNotEmpty()) toAmps(raw[iOv]) else toAmps(U("current_now")))
        val inA = if (inA0.isNaN()) Float.NaN else abs(inA0)

        var inW = Float.NaN
        var source = "no USB reading available"
        var inAOut = inA
        var inVOut = inV
        if (!inV.isNaN() && !inA.isNaN() && online) {
            inW = inV * inA
            source = "USB input (VBUS × current)"
        } else if (online && !battW.isNaN() && charging) {
            inW = battW
            inVOut = battV
            inAOut = battA
            source = "estimated from battery charge power"
        } else if (!online) {
            inW = 0f
            source = "nothing plugged in"
        }

        val loadW = if (!inW.isNaN() && !battW.isNaN() && online) (inW - battW).coerceAtLeast(0f) else Float.NaN

        val full = B("charge_full")?.toFloatOrNull()
        val counter = B("charge_counter")?.toFloatOrNull()
        val design = B("charge_full_design")?.toFloatOrNull()
        val eta = if (charging && full != null && counter != null && !battA.isNaN() && battA > 0.02f)
            ((full - counter) / 1000f) / (battA * 1000f) * 60f else Float.NaN

        val limit = listOf("input_current_max", "input_current_limit", "current_max", "pd_current_max", "sdp_current_max")
            .firstNotNullOfOrNull { toAmps(U(it)).takeIf { v -> !v.isNaN() && v > 0f } } ?: Float.NaN

        return Live(
            ts = now, connected = online, source = source,
            inW = inW, inV = inVOut, inA = inAOut,
            battW = battW, battV = battV, battA = battA, loadW = loadW,
            level = level, battTemp = battTemp, etaMin = eta,
            status = status,
            chargeType = B("charge_type") ?: "",
            usbType = U("usb_type") ?: "",
            realType = U("real_type") ?: U("type") ?: "",
            typecMode = U("typec_mode") ?: "",
            pdActive = U("pd_active") ?: "",
            inLimitA = limit,
            battCurrentLimitA = toAmps(B("constant_charge_current_max") ?: B("constant_charge_current")),
            health = B("health") ?: "",
            cycles = B("cycle_count") ?: "",
            capacityMah = if (full != null) full / 1000f else Float.NaN,
            usbNode = u ?: "none", battNode = b ?: "none",
            rootState = RootShell.state,
        )
    }
}
