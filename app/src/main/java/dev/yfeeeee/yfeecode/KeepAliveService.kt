// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager

/**
 * "Не закрываться в фоне": foreground service with wake/wifi locks so terminal sessions, bots,
 * Linux and AI generation keep running with the screen off. Started/stopped from Settings.
 * HyperOS also needs autostart + unrestricted battery for the app (hints are in Settings).
 */
class KeepAliveService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs(this).edit().putBoolean("on", false).apply()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        prefs(this).edit().putBoolean("on", true).apply()
        startForeground(3, buildNotification())
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yfeecode:keepalive")
                .apply { setReferenceCounted(false); acquire() }
            @Suppress("DEPRECATION")
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "yfeecode:keepalive")
                .apply { setReferenceCounted(false); acquire() }
        } catch (_: Throwable) { }
        return START_STICKY
    }

    override fun onDestroy() {
        try { wake?.release(); wifi?.release() } catch (_: Throwable) { }
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("keepalive", "Работа в фоне", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 3, Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP), flags)
        return Notification.Builder(this, "keepalive")
            .setContentTitle("YfeeCode работает в фоне")
            .setContentText("Терминал, боты, Linux и ИИ не заснут при выключенном экране")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Выключить", stop).build())
            .build()
    }

    companion object {
        const val ACTION_STOP = "stop"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("keepalive", Context.MODE_PRIVATE)
        fun isOn(ctx: Context): Boolean = prefs(ctx).getBoolean("on", false)
        fun set(ctx: Context, on: Boolean) {
            if (on) ctx.startForegroundService(Intent(ctx, KeepAliveService::class.java))
            else ctx.startService(Intent(ctx, KeepAliveService::class.java).setAction(ACTION_STOP))
        }
        /** Re-start after process death / reboot of the app process if the user left it on. */
        fun restore(ctx: Context) { if (isOn(ctx)) try { set(ctx, true) } catch (_: Throwable) { } }
    }
}
