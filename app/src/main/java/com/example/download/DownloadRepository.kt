package com.example.download

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import com.example.data.db.DownloadDao
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import com.example.data.db.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

@OptIn(UnstableApi::class)
class DownloadRepository(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val streamInspector: StreamInspector,
    private val directDownloadManager: DirectDownloadManager,
    private val media3DownloadHub: Media3DownloadHub,
    val mediaExporter: MediaExporter
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        startHlsProgressSyncLoop()
    }

    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()
    val completedDownloads: Flow<List<DownloadEntity>> = downloadDao.observeCompleted()

    suspend fun inspectUrl(url: String, userAgent: String = StreamInspector.DEFAULT_USER_AGENT, referer: String = ""): Result<StreamInspectionResult> {
        return streamInspector.inspect(url, userAgent, referer)
    }

    suspend fun enqueueDownload(
        inspection: StreamInspectionResult,
        customTitle: String,
        selectedVariant: HlsQualityVariant?
    ): DownloadEntity {
        val id = UUID.randomUUID().toString()
        val cleanTitle = customTitle.trim().ifBlank { inspection.suggestedTitle }

        return if (inspection.format == DownloadFormat.HLS_M3U8) {
            val requestId = "hls_$id"
            val entity = DownloadEntity(
                id = id,
                title = cleanTitle,
                url = inspection.normalizedUrl,
                format = DownloadFormat.HLS_M3U8,
                status = DownloadStatus.QUEUED,
                qualityLabel = selectedVariant?.resolution ?: "Auto",
                totalBytes = -1L,
                media3RequestId = requestId,
                mimeType = "application/x-mpegURL"
            )
            downloadDao.upsert(entity)
            media3DownloadHub.enqueueHlsDownload(
                requestId = requestId,
                masterOrVariantUrl = inspection.normalizedUrl,
                selectedVariant = selectedVariant,
                hasSeparateAudio = inspection.hasSeparateAudio
            )
            entity
        } else {
            val entity = DownloadEntity(
                id = id,
                title = cleanTitle,
                url = inspection.normalizedUrl,
                format = inspection.format,
                status = DownloadStatus.QUEUED,
                qualityLabel = if (inspection.format == DownloadFormat.AUDIO) "Áudio" else "MP4",
                totalBytes = inspection.contentLength,
                mimeType = inspection.mimeType
            )
            downloadDao.upsert(entity)
            directDownloadManager.startOrResume(id)
            entity
        }
    }

    suspend fun pauseDownload(item: DownloadEntity) {
        if (item.format == DownloadFormat.HLS_M3U8) {
            item.media3RequestId?.let { media3DownloadHub.pauseDownload(it) }
            downloadDao.upsert(item.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L))
        } else {
            directDownloadManager.pause(item.id)
        }
    }

    suspend fun resumeDownload(item: DownloadEntity) {
        if (item.format == DownloadFormat.HLS_M3U8) {
            val reqId = item.media3RequestId ?: return
            downloadDao.upsert(item.copy(status = DownloadStatus.QUEUED, errorMessage = null))
            media3DownloadHub.resumeDownload(reqId)
        } else {
            directDownloadManager.startOrResume(item.id)
        }
    }

    suspend fun retryDownload(item: DownloadEntity) {
        if (item.format == DownloadFormat.HLS_M3U8) {
            val reqId = item.media3RequestId ?: "hls_${item.id}"
            downloadDao.upsert(item.copy(status = DownloadStatus.QUEUED, errorMessage = null, media3RequestId = reqId))
            media3DownloadHub.enqueueHlsDownload(
                requestId = reqId,
                masterOrVariantUrl = item.url,
                selectedVariant = null,
                hasSeparateAudio = false
            )
        } else {
            directDownloadManager.startOrResume(item.id)
        }
    }

    suspend fun deleteDownload(item: DownloadEntity) {
        if (item.format == DownloadFormat.HLS_M3U8) {
            item.media3RequestId?.let { media3DownloadHub.removeDownload(it) }
            downloadDao.deleteById(item.id)
        } else {
            directDownloadManager.cancel(item.id)
        }
    }

    suspend fun deleteMultiple(items: List<DownloadEntity>) {
        items.forEach { deleteDownload(it) }
    }

    suspend fun pauseAllActive(items: List<DownloadEntity>) {
        items.filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
            .forEach { pauseDownload(it) }
    }

    suspend fun resumeAllPaused(items: List<DownloadEntity>) {
        items.filter { it.status == DownloadStatus.PAUSED }
            .forEach { resumeDownload(it) }
    }

    suspend fun renameDownload(item: DownloadEntity, newTitle: String) {
        val clean = newTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        if (clean.isBlank()) return
        var updatedPath = item.localFilePath
        if (item.localFilePath != null) {
            val currentFile = File(item.localFilePath)
            if (currentFile.exists()) {
                val ext = currentFile.extension
                val newFileName = if (clean.endsWith(".$ext", ignoreCase = true) || ext.isBlank()) clean else "$clean.$ext"
                val dest = File(currentFile.parentFile, newFileName)
                if (!dest.exists() && currentFile.renameTo(dest)) {
                    updatedPath = dest.absolutePath
                }
            }
        }
        downloadDao.updateRename(item.id, clean, updatedPath)
    }

    suspend fun registerExportedMp4(file: File, sourceTitle: String): DownloadEntity {
        val entity = DownloadEntity(
            id = UUID.randomUUID().toString(),
            title = file.name,
            url = file.toURI().toString(),
            format = DownloadFormat.MP4,
            status = DownloadStatus.COMPLETED,
            qualityLabel = "MP4 Exportado",
            downloadedBytes = file.length(),
            totalBytes = file.length(),
            progressPercent = 100f,
            localFilePath = file.absolutePath,
            mimeType = "video/mp4",
            completedAt = System.currentTimeMillis()
        )
        downloadDao.upsert(entity)
        return entity
    }

    fun applySettings(wifiOnly: Boolean, maxParallel: Int) {
        directDownloadManager.wifiOnly = wifiOnly
        directDownloadManager.maxParallel = maxParallel
        media3DownloadHub.setWifiOnly(wifiOnly)
        media3DownloadHub.setMaxParallelDownloads(maxParallel)
    }

    fun getStorageBreakdown(): Pair<Long, Long> {
        val directBytes = directDownloadManager.downloadsDir
            .walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
        val hlsBytes = media3DownloadHub.getCacheSizeBytes()
        return directBytes to hlsBytes
    }

    private fun startHlsProgressSyncLoop() {
        scope.launch {
            val prevBytesMap = mutableMapOf<String, Long>()
            val prevTimeMap = mutableMapOf<String, Long>()

            while (isActive) {
                runCatching {
                    val hlsEntities = downloadDao.getAllHls()
                    if (hlsEntities.isNotEmpty()) {
                        val m3Downloads = media3DownloadHub.getCurrentDownloads()
                            .associateBy { it.request.id }
                        val now = System.currentTimeMillis()

                        for (entity in hlsEntities) {
                            val dl = m3Downloads[entity.media3RequestId] ?: continue
                            val mappedStatus = when (dl.state) {
                                Download.STATE_QUEUED, Download.STATE_RESTARTING -> DownloadStatus.QUEUED
                                Download.STATE_DOWNLOADING -> DownloadStatus.DOWNLOADING
                                Download.STATE_STOPPED -> DownloadStatus.PAUSED
                                Download.STATE_COMPLETED -> DownloadStatus.COMPLETED
                                Download.STATE_FAILED -> DownloadStatus.FAILED
                                Download.STATE_REMOVING -> DownloadStatus.PAUSED
                                else -> entity.status
                            }

                            val bytesDownloaded = dl.bytesDownloaded
                            val prevBytes = prevBytesMap[entity.id] ?: bytesDownloaded
                            val prevTime = prevTimeMap[entity.id] ?: now
                            val dt = (now - prevTime).coerceAtLeast(1L)
                            val speed = if (mappedStatus == DownloadStatus.DOWNLOADING && bytesDownloaded > prevBytes) {
                                ((bytesDownloaded - prevBytes) * 1000L) / dt
                            } else {
                                0L
                            }
                            prevBytesMap[entity.id] = bytesDownloaded
                            prevTimeMap[entity.id] = now

                            val percent = when {
                                mappedStatus == DownloadStatus.COMPLETED -> 100f
                                dl.percentDownloaded >= 0f -> dl.percentDownloaded.coerceIn(0f, 100f)
                                else -> entity.progressPercent
                            }
                            val totalBytes = if (dl.contentLength > 0L) dl.contentLength else if (mappedStatus == DownloadStatus.COMPLETED) bytesDownloaded else -1L
                            val errMsg = if (mappedStatus == DownloadStatus.FAILED) "Falha no stream HLS (código ${dl.failureReason})" else null

                            if (entity.status != mappedStatus ||
                                entity.downloadedBytes != bytesDownloaded ||
                                kotlin.math.abs(entity.progressPercent - percent) >= 0.5f ||
                                entity.speedBytesPerSec != speed
                            ) {
                                downloadDao.upsert(
                                    entity.copy(
                                        status = mappedStatus,
                                        downloadedBytes = bytesDownloaded,
                                        totalBytes = totalBytes,
                                        progressPercent = percent,
                                        speedBytesPerSec = speed,
                                        errorMessage = errMsg,
                                        completedAt = if (mappedStatus == DownloadStatus.COMPLETED) {
                                            entity.completedAt ?: now
                                        } else {
                                            entity.completedAt
                                        }
                                    )
                                )
                            }
                        }
                    }
                }
                delay(650L)
            }
        }
    }
}
