package com.coyotehub.app.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.coyotehub.app.CoyoteHubApp
import com.coyotehub.app.MainActivity
import com.coyotehub.app.R

/**
 * 现代 Android 12+ connectedDevice 前台保活服务
 * 支持熄屏/后台维持 100ms 推流，通知栏直接内置「全局急停」操作按钮
 */
class BleForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EMERGENCY_STOP) {
            (application as? CoyoteHubApp)?.groupController?.emergencyStopAll("通知栏急停")
            return START_STICKY
        }

        if (intent?.action == ACTION_STOP_SERVICE) {
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val count = intent?.getIntExtra(EXTRA_CONNECTED_COUNT, 0) ?: 0
        acquireWakeLock()
        val notification = buildNotification(count)
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )
        return START_STICKY
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CoyoteHub::BleTickLock").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L) // 最长 6 小时自动释放保护
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.service_channel_desc)
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(connectedCount: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BleForegroundService::class.java).apply {
                action = ACTION_EMERGENCY_STOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("CoyoteHub 群控保活中")
            .setContentText("当前在线设备：$connectedCount 台 · 点击打开控制台")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.emergency_stop), stopIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "coyotehub_ble_service"
        private const val NOTIFICATION_ID = 47001
        const val ACTION_EMERGENCY_STOP = "com.coyotehub.app.ACTION_EMERGENCY_STOP"
        const val ACTION_STOP_SERVICE = "com.coyotehub.app.ACTION_STOP_SERVICE"
        const val EXTRA_CONNECTED_COUNT = "connected_count"

        fun startOrUpdate(context: Context, connectedCount: Int) {
            val intent = Intent(context, BleForegroundService::class.java).apply {
                putExtra(EXTRA_CONNECTED_COUNT, connectedCount)
            }
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BleForegroundService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            runCatching { context.startService(intent) }
        }
    }
}
