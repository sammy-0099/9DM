package com.example.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.resume

@OptIn(UnstableApi::class)
class Media3DownloadHub(private val context: Context) {

    companion object {
        const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "ninedm_hls_downloads"
        const val STOP_REASON_PAUSED = 1
    }

    val databaseProvider: DatabaseProvider by lazy {
        StandaloneDatabaseProvider(context.applicationContext)
    }

    private val downloadDirectory: File by lazy {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "hls_cache").apply { mkdirs() }
    }

    val downloadCache: Cache by lazy {
        SimpleCache(downloadDirectory, NoOpCacheEvictor(), databaseProvider)
    }

    val httpDataSourceFactory: DefaultHttpDataSource.Factory by lazy {
        DefaultHttpDataSource.Factory()
            .setUserAgent(StreamInspector.DEFAULT_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
    }

    val cacheDataSourceFactory: DataSource.Factory by lazy {
        CacheDataSource.Factory()
            .setCache(downloadCache)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context, httpDataSourceFactory))
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    val downloadManager: DownloadManager by lazy {
        DownloadManager(
            context.applicationContext,
            databaseProvider,
            downloadCache,
            httpDataSourceFactory,
            Executors.newFixedThreadPool(4)
        ).apply {
            maxParallelDownloads = 2
        }
    }

    val notificationHelper: DownloadNotificationHelper by lazy {
        DownloadNotificationHelper(context.applicationContext, DOWNLOAD_NOTIFICATION_CHANNEL_ID)
    }

    suspend fun enqueueHlsDownload(
        requestId: String,
        masterOrVariantUrl: String,
        selectedVariant: HlsQualityVariant?,
        hasSeparateAudio: Boolean
    ): DownloadRequest {
        val targetUri = if (!hasSeparateAudio && selectedVariant != null && selectedVariant.url.isNotBlank()) {
            selectedVariant.url
        } else {
            masterOrVariantUrl
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(targetUri))
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()

        val request = buildDownloadRequestWithHelper(requestId, mediaItem, selectedVariant)
            ?: DownloadRequest.Builder(requestId, Uri.parse(targetUri))
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()

        DownloadService.sendAddDownload(
            context.applicationContext,
            NineDmMediaDownloadService::class.java,
            request,
            /* foreground= */ false
        )
        return request
    }

    fun pauseDownload(requestId: String) {
        DownloadService.sendSetStopReason(
            context.applicationContext,
            NineDmMediaDownloadService::class.java,
            requestId,
            STOP_REASON_PAUSED,
            false
        )
    }

    fun resumeDownload(requestId: String) {
        DownloadService.sendSetStopReason(
            context.applicationContext,
            NineDmMediaDownloadService::class.java,
            requestId,
            Download.STOP_REASON_NONE,
            false
        )
    }

    fun removeDownload(requestId: String) {
        DownloadService.sendRemoveDownload(
            context.applicationContext,
            NineDmMediaDownloadService::class.java,
            requestId,
            false
        )
    }

    fun setMaxParallelDownloads(max: Int) {
        downloadManager.maxParallelDownloads = max.coerceIn(1, 4)
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        val req = if (wifiOnly) Requirements(Requirements.NETWORK_UNMETERED) else Requirements(Requirements.NETWORK)
        DownloadService.sendSetRequirements(
            context.applicationContext,
            NineDmMediaDownloadService::class.java,
            req,
            false
        )
    }

    fun getCurrentDownloads(): List<Download> {
        val result = mutableListOf<Download>()
        val cursor = downloadManager.downloadIndex.getDownloads()
        cursor.use {
            while (it.moveToNext()) {
                result.add(it.download)
            }
        }
        return result
    }

    fun getCacheSizeBytes(): Long = downloadCache.cacheSpace

    fun buildMediaItemForHls(url: String, requestId: String?): MediaItem {
        val cached = requestId?.let { runCatching { downloadManager.downloadIndex.getDownload(it) }.getOrNull() }
        return if (cached != null) {
            cached.request.toMediaItem()
        } else {
            MediaItem.Builder()
                .setUri(Uri.parse(url))
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
        }
    }

    private suspend fun buildDownloadRequestWithHelper(
        requestId: String,
        mediaItem: MediaItem,
        selectedVariant: HlsQualityVariant?
    ): DownloadRequest? = suspendCancellableCoroutine { cont ->
        val factory = DownloadHelper.Factory()
            .setRenderersFactory(DefaultRenderersFactory(context.applicationContext))
            .setDataSourceFactory(httpDataSourceFactory)
        val helper = factory.create(mediaItem)

        cont.invokeOnCancellation {
            runCatching { helper.release() }
        }

        helper.prepare(object : DownloadHelper.Callback {
            override fun onPrepared(helper: DownloadHelper, tracksInfoPrepared: Boolean) {
                try {
                    if (selectedVariant != null && selectedVariant.height > 0) {
                        val paramsBuilder = TrackSelectionParameters.Builder(context.applicationContext)
                        if (selectedVariant.width > 0 && selectedVariant.height > 0) {
                            paramsBuilder.setMaxVideoSize(selectedVariant.width, selectedVariant.height)
                            paramsBuilder.setMinVideoSize(
                                (selectedVariant.width * 0.7f).toInt(),
                                (selectedVariant.height * 0.7f).toInt()
                            )
                        }
                        if (selectedVariant.bandwidth > 0) {
                            paramsBuilder.setMaxVideoBitrate(selectedVariant.bandwidth + 50_000)
                        }
                        for (periodIndex in 0 until helper.periodCount) {
                            helper.clearTrackSelections(periodIndex)
                            helper.addTrackSelection(periodIndex, paramsBuilder.build())
                        }
                    }
                    val req = helper.getDownloadRequest(requestId, null)
                    helper.release()
                    if (cont.isActive) cont.resume(req)
                } catch (_: Throwable) {
                    runCatching { helper.release() }
                    if (cont.isActive) cont.resume(null)
                }
            }

            override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                runCatching { helper.release() }
                if (cont.isActive) cont.resume(null)
            }
        })
    }
}
