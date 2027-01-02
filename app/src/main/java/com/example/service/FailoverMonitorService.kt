package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.V2FailoverApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class FailoverMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    @Volatile
    private var lastNotificationText: String = "Запуск проверки YouTube и Telegram…"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ServiceKeepAlivePrefs.setMonitorDesiredRunning(this, false)
            stopMonitoring()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent == null) {
            // OS restarted START_STICKY service after kill / Clear All — only continue if user had it enabled
            if (!ServiceKeepAlivePrefs.isMonitorDesiredRunning(this)) {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        } else {
            ServiceKeepAlivePrefs.setMonitorDesiredRunning(this, true)
        }

        if (!startForegroundWithNotif(lastNotificationText)) {
            stopSelf()
            return START_NOT_STICKY
        }

        startMonitoring()
        return START_STICKY
    }

    private fun startForegroundWithNotif(text: String): Boolean {
        lastNotificationText = text
        val notif = buildNotification(text)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (ServiceKeepAlivePrefs.isMonitorDesiredRunning(this)) {
            startForegroundWithNotif(lastNotificationText)
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun startMonitoring() {
        if (loopJob?.isActive == true) return
        val repo = (application as V2FailoverApp).repository
        repo.setServiceRunning(true)

        loopJob = scope.launch {
            var lastSubAutoCheckMs = 0L
            while (isActive) {
                try {
                    val settings = repo.settingsRepo.getSnapshot()
                    val result = repo.runProbeNow(triggerSource = "auto")
                    val statusText = when {
                        result == null -> repo.runtime.value.statusHeadline
                        result.allOk -> "YT и TG OK • ${result.totalLatencyMs} мс (${result.proxyTarget})"
                        else -> "Сбой: ${result.summaryReason.ifBlank { "недоступен" }}"
                    }
                    updateNotification(statusText)

                    val nowMs = System.currentTimeMillis()
                    if (settings.autoUpdateSubscriptionsEnabled && nowMs - lastSubAutoCheckMs >= 30L * 60_000L) {
                        lastSubAutoCheckMs = nowMs
                        runCatching { repo.autoUpdateDueSubscriptionsIfNeeded(nowMs) }
                    }

                    val sleepSec = if (result != null && !result.allOk) {
                        settings.retryDelaySec
                    } else {
                        settings.checkIntervalSec
                    }
                    delay(sleepSec * 1000L)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    delay(30_000L)
                }
            }
        }
    }

    private fun stopMonitoring() {
        loopJob?.cancel()
        loopJob = null
        (application as? V2FailoverApp)?.repository?.setServiceRunning(false)
    }

    override fun onDestroy() {
        stopMonitoring()
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        lastNotificationText = text
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, FailoverMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.monitor_stop_service), stopPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "v2failover_monitor_channel"
        const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.example.action.STOP_MONITOR"

        fun start(context: Context) {
            val intent = Intent(context, FailoverMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FailoverMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
