package com.neontap.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Foreground service hosting the overlay. Started only by the user from the app. */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.neontap.app.START"
        const val ACTION_STOP = "com.neontap.app.STOP"
        const val ACTION_STOP_ALL = "com.neontap.app.STOP_ALL"
        const val ACTION_EDIT_TARGET = "com.neontap.app.EDIT_TARGET"
        const val EXTRA_BUTTON_ID = "button_id"
        private const val CHANNEL_ID = "neontap_overlay"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var instance: OverlayService? = null
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, OverlayService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, OverlayService::class.java))
        }
    }

    private var overlay: OverlayManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Overlay status", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (overlay == null) {
            overlay = OverlayManager(this).also { it.show() }
            ServiceState.notifyChanged()
        }
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_STOP_ALL -> Automation.engine.stopAll()
            ACTION_EDIT_TARGET -> overlay?.beginTargetEdit(intent?.getIntExtra(EXTRA_BUTTON_ID, 1) ?: 1)
            else -> {}
        }
        return START_NOT_STICKY
    }

    fun refresh() {
        overlay?.refresh()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onDisplayChanged()
    }

    override fun onDestroy() {
        overlay?.destroy()
        overlay = null
        Automation.engine.stopAll()
        instance = null
        ServiceState.notifyChanged()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val openPi = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), flags)
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), flags
        )
        val stopAllPi = PendingIntent.getService(
            this, 3, Intent(this, OverlayService::class.java).setAction(ACTION_STOP_ALL), flags
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_stat_neon)
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_neon)
            .setContentTitle("NEON TAP overlay is on")
            .setContentText("Floating controls are visible. Tap to open the app.")
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(icon, "Stop clicking", stopAllPi).build())
            .addAction(Notification.Action.Builder(icon, "Close overlay", stopPi).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }
}
