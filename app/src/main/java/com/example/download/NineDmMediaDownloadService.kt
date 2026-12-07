package com.example.download

import android.app.Notification
import androidx.annotation.OptIn
import androidx.media3.common.util.NotificationUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.example.NineDmApplication
import com.example.R

@OptIn(UnstableApi::class)
class NineDmMediaDownloadService : DownloadService(
    FOREGROUND_NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    Media3DownloadHub.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
    R.string.notification_channel_downloads,
    0
) {
    companion object {
        private const val FOREGROUND_NOTIFICATION_ID = 1002
    }

    override fun onCreate() {
        NotificationUtil.createNotificationChannel(
            this,
            Media3DownloadHub.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
            R.string.notification_channel_downloads,
            0,
            NotificationUtil.IMPORTANCE_LOW
        )
        super.onCreate()
    }

    override fun getDownloadManager(): DownloadManager {
        return (application as NineDmApplication).container.media3DownloadHub.downloadManager
    }

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int
    ): Notification {
        val hub = (application as NineDmApplication).container.media3DownloadHub
        return hub.notificationHelper.buildProgressNotification(
            this,
            R.drawable.ic_launcher_foreground,
            null,
            "9DM • Baixando stream HLS",
            downloads,
            notMetRequirements
        )
    }
}
