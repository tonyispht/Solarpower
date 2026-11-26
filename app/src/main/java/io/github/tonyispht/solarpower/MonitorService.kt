package io.github.tonyispht.solarpower

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var wl: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        Monitor.ensureChannels(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, buildNotification("Starting…"), type)
        Monitor.serviceRunning.value = true

        if (Prefs.keepAwake.value && wl == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "solarpower:monitor").apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        if (job == null) {
            val ctx = applicationContext
            job = scope.launch {
                Monitor.init(ctx)
                var n = 0
                while (isActive) {
                    try {
                        Monitor.sampleOnce(ctx)
                        if (n++ % 3 == 0) updateNotification()
                    } catch (_: Exception) {}
                    delay(Prefs.intervalSec.value * 1000L)
                }
            }
        }
        return START_STICKY
    }

    private fun updateNotification() {
        val l = Monitor.live.value
        val text = if (!l.connected) "No solar input detected"
        else "%.1f W  •  %.2f V  %.2f A  •  today %.1f Wh".format(
            if (l.inW.isNaN()) 0f else l.inW,
            if (l.inV.isNaN()) 0f else l.inV,
            if (l.inA.isNaN()) 0f else l.inA,
            Monitor.today().wh
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(1, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MonitorService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, Monitor.CH_LIVE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("Solar Power")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        Monitor.serviceRunning.value = false
        job?.cancel()
        scope.cancel()
        try { wl?.release() } catch (_: Exception) {}
        super.onDestroy()
    }
}
