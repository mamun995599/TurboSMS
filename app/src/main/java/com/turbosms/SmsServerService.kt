package com.turbosms

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.*

class SmsServerService : Service() {

    companion object {
        const val ACTION_START = "com.turbosms.START"
        const val ACTION_STOP = "com.turbosms.STOP"
        const val ACTION_STATUS_UPDATE = "com.turbosms.STATUS_UPDATE"
        const val ACTION_DEVICE_UPDATE = "com.turbosms.DEVICE_UPDATE"
        const val ACTION_SMS_STATS_UPDATE = "com.turbosms.SMS_STATS_UPDATE"

        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "TurboSMSChannel"

        var isRunning = false
            private set
    }

    private var httpServer: TurboHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var currentPort = 9000

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val port = intent.getIntExtra("port", 9000)
                startServer(port)
            }
            ACTION_STOP -> {
                stopServer()
            }
        }
        return START_STICKY
    }

    private fun startServer(port: Int) {
        if (isRunning) return

        currentPort = port

        try {
            httpServer = TurboHttpServer(port, this).apply {
                start()
            }
            isRunning = true

            startForeground(NOTIFICATION_ID, createNotification("Server running on port $port"))
            broadcastStatus(true, port)

        } catch (e: Exception) {
            e.printStackTrace()
            stopSelf()
        }
    }

    private fun stopServer() {
        httpServer?.stop()
        httpServer = null
        isRunning = false

        broadcastStatus(false, 0)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }

            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(content: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SmsServerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Turbo SMS Server")
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .addAction(R.drawable.ic_stop, "Stop Server", stopPendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "TurboSMS::ServerWakeLock"
        ).apply {
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
        wakeLock = null
    }

    private fun broadcastStatus(isRunning: Boolean, port: Int) {
        val intent = Intent(ACTION_STATUS_UPDATE).apply {
            putExtra("isRunning", isRunning)
            putExtra("port", port)
        }
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
    }

    fun broadcastDeviceUpdate(devices: List<DeviceInfo>) {
        val intent = Intent(ACTION_DEVICE_UPDATE).apply {
            putParcelableArrayListExtra("devices", ArrayList(devices))
        }
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
    }

    fun broadcastSmsStats(sent: Int, failed: Int, pending: Int) {
        val intent = Intent(ACTION_SMS_STATS_UPDATE).apply {
            putExtra("sent", sent)
            putExtra("failed", failed)
            putExtra("pending", pending)
        }
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
    }

    fun updateNotification(content: String) {
        val notification = createNotification(content)
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        releaseWakeLock()
        httpServer?.stop()
        isRunning = false
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep service running even when app is swiped away
        super.onTaskRemoved(rootIntent)
    }
}