package com.example.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.NineDmApplication
import com.example.R
import com.example.data.db.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DirectDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Preparando downloads…", 0, indeterminate = true))
        observeDownloads()
    }

    private fun observeDownloads() {
        val container = (application as NineDmApplication).container
        observerJob?.cancel()
        observerJob = scope.launch {
            container.downloadDao.observeAll().collectLatest { list ->
                val active = list.filter {
                    it.format != com.example.data.db.DownloadFormat.HLS_M3U8 &&
                        (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED)
                }
                if (active.isEmpty() && !container.directDownloadManager.isAnyActive()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else if (active.isNotEmpty()) {
                    val primary = active.firstOrNull { it.status == DownloadStatus.DOWNLOADING } ?: active.first()
                    val avgProgress = active.map { it.progressPercent.toInt() }.average().toInt().coerceIn(0, 100)
                    val title = if (active.size == 1) primary.title else "${active.size} downloads em andamento"
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(
                        NOTIFICATION_ID,
                        buildNotification(
                            title,
                            avgProgress,
                            indeterminate = primary.totalBytes <= 0L
                        )
                    )
                }
            }
        }
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("9DM • Downloads")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_downloads),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ninedm_direct_downloads"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, DirectDownloadService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopIfIdle(context: Context) {
            context.stopService(Intent(context, DirectDownloadService::class.java))
        }
    }
}
