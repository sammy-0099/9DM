package com.example

import android.app.Application
import com.example.ads.AdMobManager
import com.example.data.db.NineDmDatabase
import com.example.data.prefs.SettingsRepository
import com.example.download.DirectDownloadManager
import com.example.download.DownloadRepository
import com.example.download.Media3DownloadHub
import com.example.download.MediaExporter
import com.example.download.StreamInspector
import com.example.media.DeviceMediaRepository
import com.example.media.PhoneFileExplorerRepository
import com.example.player.PlayerControllerManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val database: NineDmDatabase = NineDmDatabase.getInstance(application)
    val downloadDao = database.downloadDao()
    val localMediaDao = database.localMediaDao()

    val settingsRepository = SettingsRepository(application)
    val adMobManager = AdMobManager(application)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val streamInspector = StreamInspector(okHttpClient)
    val media3DownloadHub = Media3DownloadHub(application)
    val directDownloadManager = DirectDownloadManager(application, okHttpClient, streamInspector, downloadDao)
    val mediaExporter = MediaExporter(application, media3DownloadHub)

    val downloadRepository = DownloadRepository(
        context = application,
        downloadDao = downloadDao,
        streamInspector = streamInspector,
        directDownloadManager = directDownloadManager,
        media3DownloadHub = media3DownloadHub,
        mediaExporter = mediaExporter
    )

    val deviceMediaRepository = DeviceMediaRepository(application, localMediaDao)
    val phoneFileExplorerRepository = PhoneFileExplorerRepository(application)
    val playerControllerManager = PlayerControllerManager(application, media3DownloadHub)
}

class NineDmApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.adMobManager.initializeAsync()
    }
}
