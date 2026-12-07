package com.example.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import com.example.data.db.DownloadDao
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import com.example.data.db.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

class DirectDownloadManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val streamInspector: StreamInspector,
    private val downloadDao: DownloadDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val queueMutex = Mutex()

    @Volatile
    var maxParallel: Int = 2

    @Volatile
    var wifiOnly: Boolean = false

    val downloadsDir: File by lazy {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        File(base, "9DM").apply { mkdirs() }
    }

    private val hlsNativeDownloader by lazy {
        HlsNativeDownloader(
            context = context,
            okHttpClient = okHttpClient,
            streamInspector = streamInspector,
            downloadDao = downloadDao,
            downloadsDir = downloadsDir
        )
    }

    fun startOrResume(downloadId: String) {
        scope.launch {
            val item = downloadDao.getById(downloadId) ?: return@launch
            if (item.status == DownloadStatus.COMPLETED) return@launch
            downloadDao.upsert(
                item.copy(
                    status = DownloadStatus.QUEUED,
                    errorMessage = null,
                    speedBytesPerSec = 0L
                )
            )
            DirectDownloadService.start(context)
            scheduleNext()
        }
    }

    fun pause(downloadId: String) {
        activeJobs.remove(downloadId)?.cancel()
        scope.launch {
            val item = downloadDao.getById(downloadId) ?: return@launch
            if (item.status != DownloadStatus.COMPLETED) {
                downloadDao.upsert(
                    item.copy(
                        status = DownloadStatus.PAUSED,
                        speedBytesPerSec = 0L
                    )
                )
            }
            scheduleNext()
        }
    }

    fun cancel(downloadId: String) {
        activeJobs.remove(downloadId)?.cancel()
        scope.launch {
            val item = downloadDao.getById(downloadId)
            item?.localFilePath?.let { path ->
                runCatching { File(path).delete() }
                runCatching { File("$path.part").delete() }
            }
            hlsNativeDownloader.cleanupWorkDir(downloadId)
            downloadDao.deleteById(downloadId)
            scheduleNext()
        }
    }

    fun isAnyActive(): Boolean = activeJobs.isNotEmpty()

    private suspend fun scheduleNext() = queueMutex.withLock {
        if (activeJobs.size >= maxParallel) return@withLock
        val candidates = downloadDao.getActiveOrQueued()
            .filter { !activeJobs.containsKey(it.id) }
            .sortedBy { it.createdAt }

        for (candidate in candidates) {
            if (activeJobs.size >= maxParallel) break
            launchDownloadJob(candidate)
        }
        if (activeJobs.isEmpty()) {
            DirectDownloadService.stopIfIdle(context)
        }
    }

    private fun launchDownloadJob(initialItem: DownloadEntity) {
        val job = scope.launch {
            try {
                if (wifiOnly && !isOnUnmeteredWifi()) {
                    downloadDao.upsert(
                        initialItem.copy(
                            status = DownloadStatus.PAUSED,
                            speedBytesPerSec = 0L,
                            errorMessage = "Aguardando Wi-Fi (configurado em Ajustes)"
                        )
                    )
                    return@launch
                }

                if (initialItem.format == DownloadFormat.HLS_M3U8) {
                    hlsNativeDownloader.downloadHlsToFile(initialItem)
                    return@launch
                }

                val targetFile = resolveTargetFile(initialItem)
                val partFile = File("${targetFile.absolutePath}.part")
                val existingBytes = if (partFile.exists()) partFile.length() else 0L

                downloadDao.upsert(
                    initialItem.copy(
                        status = DownloadStatus.DOWNLOADING,
                        localFilePath = targetFile.absolutePath,
                        downloadedBytes = existingBytes,
                        errorMessage = null
                    )
                )

                val (ua, referer, cookies) = parseHeaders(initialItem.headersJson)
                val reqBuilder = streamInspector.buildRequest(initialItem.url, ua, referer, cookies).get()
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }

                okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        if (response.code == 416 && partFile.exists()) {
                            partFile.delete()
                        }
                        error("Erro HTTP ${response.code}")
                    }

                    val body = response.body ?: error("Resposta vazia do servidor")
                    val isResumed206 = response.code == 206 && existingBytes > 0L
                    val bodyLength = body.contentLength()
                    val totalBytes = when {
                        isResumed206 && bodyLength > 0L -> existingBytes + bodyLength
                        !isResumed206 && bodyLength > 0L -> bodyLength
                        else -> initialItem.totalBytes
                    }

                    if (!isResumed206 && partFile.exists()) {
                        partFile.delete()
                    }

                    var currentDownloaded = if (isResumed206) existingBytes else 0L
                    var lastReportTime = System.currentTimeMillis()
                    var bytesSinceLastReport = 0L

                    val buffer = ByteArray(32 * 1024)
                    body.byteStream().use { input ->
                        FileOutputStream(partFile, isResumed206).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                currentDownloaded += read
                                bytesSinceLastReport += read

                                val now = System.currentTimeMillis()
                                val elapsed = now - lastReportTime
                                if (elapsed >= 450L) {
                                    val speed = (bytesSinceLastReport * 1000L) / elapsed.coerceAtLeast(1L)
                                    val percent = if (totalBytes > 0L) {
                                        ((currentDownloaded.toFloat() / totalBytes.toFloat()) * 100f).coerceIn(0f, 100f)
                                    } else {
                                        0f
                                    }
                                    downloadDao.upsert(
                                        initialItem.copy(
                                            status = DownloadStatus.DOWNLOADING,
                                            localFilePath = targetFile.absolutePath,
                                            downloadedBytes = currentDownloaded,
                                            totalBytes = totalBytes,
                                            progressPercent = percent,
                                            speedBytesPerSec = speed
                                        )
                                    )
                                    lastReportTime = now
                                    bytesSinceLastReport = 0L
                                }
                            }
                            output.flush()
                        }
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }

                    val durationMs = extractMediaDurationMs(targetFile)
                    val finalSize = targetFile.length()
                    downloadDao.upsert(
                        initialItem.copy(
                            status = DownloadStatus.COMPLETED,
                            localFilePath = targetFile.absolutePath,
                            downloadedBytes = finalSize,
                            totalBytes = finalSize,
                            progressPercent = 100f,
                            speedBytesPerSec = 0L,
                            durationMs = durationMs,
                            completedAt = System.currentTimeMillis(),
                            errorMessage = null
                        )
                    )
                }
            } catch (_: CancellationException) {
                // Paused or cancelled cleanly
            } catch (t: Throwable) {
                val latest = downloadDao.getById(initialItem.id) ?: initialItem
                if (latest.status != DownloadStatus.PAUSED) {
                    downloadDao.upsert(
                        latest.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            errorMessage = t.localizedMessage ?: "Falha no download"
                        )
                    )
                }
            } finally {
                activeJobs.remove(initialItem.id)
                scheduleNext()
            }
        }
        activeJobs[initialItem.id] = job
    }

    private fun parseHeaders(json: String): Triple<String, String, String> {
        if (json.isBlank()) return Triple(StreamInspector.DEFAULT_USER_AGENT, "", "")
        return runCatching {
            val obj = JSONObject(json)
            Triple(
                obj.optString("userAgent", StreamInspector.DEFAULT_USER_AGENT),
                obj.optString("referer", ""),
                obj.optString("cookies", "")
            )
        }.getOrDefault(Triple(StreamInspector.DEFAULT_USER_AGENT, "", ""))
    }

    private fun resolveTargetFile(item: DownloadEntity): File {
        item.localFilePath?.let { existing ->
            val f = File(existing)
            if (f.parentFile?.exists() == true) return f
        }
        val safeBase = item.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "video_9dm" }
        val ext = when {
            safeBase.contains(".") && safeBase.substringAfterLast(".").length in 2..5 -> ""
            item.format == DownloadFormat.AUDIO -> ".mp3"
            else -> ".mp4"
        }
        var candidate = File(downloadsDir, "$safeBase$ext")
        var counter = 1
        while (candidate.exists() || File("${candidate.absolutePath}.part").exists()) {
            val stem = safeBase.substringBeforeLast(".")
            val suffix = if (safeBase.contains(".") && ext.isEmpty()) ".${safeBase.substringAfterLast(".")}" else ext
            candidate = File(downloadsDir, "${stem}_$counter$suffix")
            counter++
        }
        return candidate
    }

    private fun extractMediaDurationMs(file: File): Long {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(file.absolutePath)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            retriever.release()
            dur
        }.getOrDefault(0L)
    }

    private fun isOnUnmeteredWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
