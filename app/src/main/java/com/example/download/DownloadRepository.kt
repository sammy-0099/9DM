package com.example.download

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.example.data.db.DownloadDao
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import com.example.data.db.DownloadStatus
import kotlinx.coroutines.flow.Flow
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
    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()
    val completedDownloads: Flow<List<DownloadEntity>> = downloadDao.observeCompleted()

    suspend fun inspectUrl(
        url: String,
        userAgent: String = StreamInspector.DEFAULT_USER_AGENT,
        referer: String = "",
        cookies: String = ""
    ): Result<StreamInspectionResult> {
        return streamInspector.inspect(url, userAgent, referer, cookies)
    }

    suspend fun enqueueDownload(
        inspection: StreamInspectionResult,
        customTitle: String,
        selectedVariant: HlsQualityVariant?
    ): DownloadEntity {
        val id = UUID.randomUUID().toString()
        val cleanTitle = customTitle.trim().ifBlank { inspection.suggestedTitle }
        val headersJson = inspection.serializeHeadersJson()

        val entity = if (inspection.format == DownloadFormat.HLS_M3U8) {
            DownloadEntity(
                id = id,
                title = cleanTitle,
                url = inspection.normalizedUrl,
                format = DownloadFormat.HLS_M3U8,
                status = DownloadStatus.QUEUED,
                qualityLabel = selectedVariant?.resolution ?: "Auto",
                totalBytes = -1L,
                streamKeysSerialized = selectedVariant?.url ?: inspection.normalizedUrl,
                headersJson = headersJson,
                mimeType = "video/mp4"
            )
        } else {
            DownloadEntity(
                id = id,
                title = cleanTitle,
                url = inspection.normalizedUrl,
                format = inspection.format,
                status = DownloadStatus.QUEUED,
                qualityLabel = if (inspection.format == DownloadFormat.AUDIO) "Áudio" else "MP4",
                totalBytes = inspection.contentLength,
                headersJson = headersJson,
                mimeType = inspection.mimeType
            )
        }

        downloadDao.upsert(entity)
        directDownloadManager.startOrResume(id)
        return entity
    }

    suspend fun pauseDownload(item: DownloadEntity) {
        directDownloadManager.pause(item.id)
    }

    suspend fun resumeDownload(item: DownloadEntity) {
        directDownloadManager.startOrResume(item.id)
    }

    suspend fun retryDownload(item: DownloadEntity) {
        directDownloadManager.startOrResume(item.id)
    }

    suspend fun deleteDownload(item: DownloadEntity) {
        item.media3RequestId?.let { media3DownloadHub.removeDownload(it) }
        directDownloadManager.cancel(item.id)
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
    }

    fun getStorageBreakdown(): Pair<Long, Long> {
        val directBytes = directDownloadManager.downloadsDir
            .walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
        val workBytes = File(context.cacheDir, "hls_work")
            .walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
        return directBytes to (workBytes + media3DownloadHub.getCacheSizeBytes())
    }
}
