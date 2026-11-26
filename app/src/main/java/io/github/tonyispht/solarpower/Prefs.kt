package io.github.tonyispht.solarpower

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class Pref<T : Any>(val key: String, val def: T) {
    var value: T by mutableStateOf(def)
        private set

    @Suppress("UNCHECKED_CAST")
    fun load(sp: SharedPreferences) {
        value = when (def) {
            is Float -> sp.getFloat(key, def) as T
            is Boolean -> sp.getBoolean(key, def) as T
            is Int -> sp.getInt(key, def) as T
            is String -> (sp.getString(key, def) ?: def) as T
            else -> def
        }
    }

    fun set(v: T) {
        value = v
        val e = Prefs.sp.edit()
        when (v) {
            is Float -> e.putFloat(key, v)
            is Boolean -> e.putBoolean(key, v)
            is Int -> e.putInt(key, v)
            is String -> e.putString(key, v)
        }
        e.apply()
    }
}

object Prefs {
    lateinit var sp: SharedPreferences

    val ratedW = Pref("ratedW", 20f)
    val intervalSec = Pref("intervalSec", 1)
    val logEverySec = Pref("logEverySec", 5)
    val useRoot = Pref("useRoot", true)
    val keepAwake = Pref("keepAwake", true)
    val keepScreenOn = Pref("keepScreenOn", false)
    val alertsOn = Pref("alertsOn", true)
    val alertConnect = Pref("alertConnect", true)
    val lowW = Pref("lowW", 2f)
    val tempLimit = Pref("tempLimit", 42f)
    val vPath = Pref("vPath", "")
    val iPath = Pref("iPath", "")

    private val all get() = listOf<Pref<*>>(
        ratedW, intervalSec, logEverySec, useRoot, keepAwake, keepScreenOn,
        alertsOn, alertConnect, lowW, tempLimit, vPath, iPath
    )

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("solarpower", Context.MODE_PRIVATE)
        all.forEach { it.load(sp) }
    }

    // Energy ledger: "yyyy-MM-dd,wh,peakW;..." kept for the last 60 days.
    var daysRaw: String
        get() = sp.getString("days", "") ?: ""
        set(v) { sp.edit().putString("days", v).apply() }
    var lifetimeWh: Float
        get() = sp.getFloat("lifetimeWh", 0f)
        set(v) { sp.edit().putFloat("lifetimeWh", v).apply() }
    var allTimePeakW: Float
        get() = sp.getFloat("allTimePeakW", 0f)
        set(v) { sp.edit().putFloat("allTimePeakW", v).apply() }
}
