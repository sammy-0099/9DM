package com.example.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.example.data.db.DownloadDao
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * Pure-Kotlin + Android Media3 Transformer HLS (.m3u8) downloader & MP4 muxer.
 * Zero FFmpeg binary bloat while supporting quality selection, custom headers/cookies,
 * AES-128 decryption, fMP4 init maps, pause/resume per segment, and MP4 output.
 */
class HlsNativeDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val streamInspector: StreamInspector,
    private val downloadDao: DownloadDao,
    private val downloadsDir: File
) {
    private val keyCache = ConcurrentHashMap<String, ByteArray>()

    data class HlsSegment(
        val index: Int,
        val url: String,
        val initMapUrl: String?,
        val keyMethod: String?,
        val keyUrl: String?,
        val ivHex: String?,
        val mediaSequence: Long,
        val byteRange: Pair<Long, Long>? = null
    )

    data class HlsPlaylistPlan(
        val segments: List<HlsSegment>,
        val isFmp4: Boolean
    )

    suspend fun downloadHlsToFile(item: DownloadEntity) = withContext(Dispatchers.IO) {
        val (userAgent, referer, cookies) = parseHeaders(item.headersJson)
        val initialTargetUrl = item.streamKeysSerialized?.takeIf { it.startsWith("http") } ?: item.url

        downloadDao.upsert(
            item.copy(
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null
            )
        )

        val resolvedMediaPlaylistUrl = resolveToMediaPlaylistUrl(initialTargetUrl, userAgent, referer, cookies)
        val playlistText = fetchText(resolvedMediaPlaylistUrl, userAgent, referer, cookies)
        val plan = parseMediaPlaylist(resolvedMediaPlaylistUrl, playlistText)
        require(plan.segments.isNotEmpty()) { "Playlist HLS vazia ou stream ao vivo sem segmentos" }

        val workDir = File(context.cacheDir, "hls_work/${item.id}").apply { mkdirs() }
        val totalSegs = plan.segments.size
        var totalDownloadedBytes = 0L
        var lastReportMs = System.currentTimeMillis()
        var bytesSinceLastReport = 0L

        // Download optional fMP4 init segment first
        val initUrl = plan.segments.firstOrNull { it.initMapUrl != null }?.initMapUrl
        val initFile = if (initUrl != null) {
            val f = File(workDir, "init.mp4")
            if (!f.exists() || f.length() == 0L) {
                downloadBinaryToFile(initUrl, f, userAgent, referer, cookies, null)
            }
            f
        } else null

        // Download every segment (skipping already completed segments for instant Pause/Resume!)
        for (seg in plan.segments) {
            currentCoroutineContext().ensureActive()
            val segFile = File(workDir, "seg_%05d.bin".format(seg.index))
            val doneMarker = File(workDir, "seg_%05d.ok".format(seg.index))

            val segBytes: Long = if (doneMarker.exists() && segFile.exists() && segFile.length() > 0L) {
                segFile.length()
            } else {
                val rawBytes = downloadBytes(seg.url, userAgent, referer, cookies, seg.byteRange)
                val decrypted = if (seg.keyMethod == "AES-128" && !seg.keyUrl.isNullOrBlank()) {
                    decryptAes128(rawBytes, seg, userAgent, referer, cookies)
                } else {
                    rawBytes
                }
                FileOutputStream(segFile).use { it.write(decrypted) }
                doneMarker.writeText("1")
                decrypted.size.toLong()
            }

            totalDownloadedBytes += segBytes
            bytesSinceLastReport += segBytes

            val now = System.currentTimeMillis()
            val elapsed = now - lastReportMs
            if (elapsed >= 350L || seg.index == totalSegs - 1) {
                val speed = if (elapsed > 0L) (bytesSinceLastReport * 1000L) / elapsed else 0L
                val pct = ((seg.index + 1).toFloat() / totalSegs.toFloat()) * 92f
                val estTotal = if (seg.index > 0) (totalDownloadedBytes * totalSegs) / (seg.index + 1) else -1L
                downloadDao.upsert(
                    item.copy(
                        status = DownloadStatus.DOWNLOADING,
                        downloadedBytes = totalDownloadedBytes,
                        totalBytes = estTotal,
                        progressPercent = pct.coerceIn(1f, 92f),
                        speedBytesPerSec = speed,
                        errorMessage = null
                    )
                )
                lastReportMs = now
                bytesSinceLastReport = 0L
            }
        }

        currentCoroutineContext().ensureActive()

        // Concatenate into intermediate file
        val cleanBase = item.title
            .substringBeforeLast(".")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "video_hls" }

        val rawCombinedExt = if (plan.isFmp4) "mp4" else "ts"
        val rawCombinedFile = uniqueTargetFile(cleanBase, rawCombinedExt)

        FileOutputStream(rawCombinedFile).use { out ->
            if (initFile != null && initFile.exists()) {
                initFile.inputStream().use { it.copyTo(out, 64 * 1024) }
            }
            for (seg in plan.segments) {
                currentCoroutineContext().ensureActive()
                val segFile = File(workDir, "seg_%05d.bin".format(seg.index))
                if (segFile.exists()) {
                    segFile.inputStream().use { it.copyTo(out, 64 * 1024) }
                }
            }
            out.flush()
        }

        // Convert .ts -> .mp4 cleanly via Android Media3 Transformer (falls back safely to .ts if device codec rejects)
        var finalFile = rawCombinedFile
        if (!plan.isFmp4) {
            downloadDao.upsert(
                item.copy(
                    status = DownloadStatus.DOWNLOADING,
                    downloadedBytes = rawCombinedFile.length(),
                    totalBytes = rawCombinedFile.length(),
                    progressPercent = 95f,
                    speedBytesPerSec = 0L
                )
            )
            val mp4Candidate = uniqueTargetFile(cleanBase, "mp4")
            val remuxed = remuxTsToMp4(rawCombinedFile, mp4Candidate)
            if (remuxed && mp4Candidate.exists() && mp4Candidate.length() > 1024L) {
                rawCombinedFile.delete()
                finalFile = mp4Candidate
            } else {
                runCatching { mp4Candidate.delete() }
            }
        }

        // Clean temporary work segments
        runCatching { workDir.deleteRecursively() }

        val finalSize = finalFile.length()
        val durationMs = extractDuration(finalFile)
        val finalMime = if (finalFile.extension.equals("mp4", true)) "video/mp4" else "video/mp2t"

        downloadDao.upsert(
            item.copy(
                status = DownloadStatus.COMPLETED,
                title = finalFile.name,
                localFilePath = finalFile.absolutePath,
                downloadedBytes = finalSize,
                totalBytes = finalSize,
                progressPercent = 100f,
                speedBytesPerSec = 0L,
                mimeType = finalMime,
                durationMs = durationMs,
                completedAt = System.currentTimeMillis(),
                errorMessage = null
            )
        )
    }

    fun cleanupWorkDir(downloadId: String) {
        runCatching { File(context.cacheDir, "hls_work/$downloadId").deleteRecursively() }
    }

    private suspend fun resolveToMediaPlaylistUrl(
        url: String,
        userAgent: String,
        referer: String,
        cookies: String
    ): String {
        val text = fetchText(url, userAgent, referer, cookies)
        if (!text.contains("#EXT-X-STREAM-INF")) {
            return url
        }
        // Master playlist passed directly — pick highest bandwidth variant
        val lines = text.lines().map { it.trim() }
        var bestUrl: String? = null
        var bestBw = -1
        for (i in lines.indices) {
            if (lines[i].startsWith("#EXT-X-STREAM-INF:")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toIntOrNull() ?: 0
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                if (j < lines.size && bw >= bestBw) {
                    bestBw = bw
                    bestUrl = resolveUrl(url, lines[j])
                }
            }
        }
        return bestUrl ?: url
    }

    private fun parseMediaPlaylist(baseUrl: String, content: String): HlsPlaylistPlan {
        val lines = content.lines().map { it.trim() }
        val segments = mutableListOf<HlsSegment>()
        var currentSeq = 0L
        var currentInitMap: String? = null
        var currentKeyMethod: String? = null
        var currentKeyUrl: String? = null
        var currentIvHex: String? = null
        var nextByteRange: Pair<Long, Long>? = null
        var lastRangeEnd = 0L
        var isSegmentExpected = false

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    currentSeq = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    if (uri != null) currentInitMap = resolveUrl(baseUrl, uri)
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([^,]+)").find(line)?.groupValues?.get(1)?.trim()
                    currentKeyMethod = method
                    if (method == "NONE") {
                        currentKeyUrl = null
                        currentIvHex = null
                    } else {
                        val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                        currentKeyUrl = uri?.let { resolveUrl(baseUrl, it) }
                        currentIvHex = Regex("IV=0[xX]([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val spec = line.substringAfter(":").trim()
                    val len = spec.substringBefore("@").toLongOrNull()
                    val offset = if (spec.contains("@")) spec.substringAfter("@").toLongOrNull() else lastRangeEnd
                    if (len != null && offset != null) {
                        nextByteRange = offset to (offset + len - 1L)
                        lastRangeEnd = offset + len
                    }
                }
                line.startsWith("#EXTINF:") -> {
                    isSegmentExpected = true
                }
                line.isNotEmpty() && !line.startsWith("#") && isSegmentExpected -> {
                    val segUrl = resolveUrl(baseUrl, line)
                    segments += HlsSegment(
                        index = segments.size,
                        url = segUrl,
                        initMapUrl = currentInitMap,
                        keyMethod = currentKeyMethod,
                        keyUrl = currentKeyUrl,
                        ivHex = currentIvHex,
                        mediaSequence = currentSeq + segments.size,
                        byteRange = nextByteRange
                    )
                    nextByteRange = null
                    isSegmentExpected = false
                }
            }
        }

        val isFmp4 = currentInitMap != null ||
            segments.firstOrNull()?.url?.substringBefore("?")?.lowercase()?.let {
                it.endsWith(".m4s") || it.endsWith(".mp4")
            } == true

        return HlsPlaylistPlan(segments, isFmp4)
    }

    private fun decryptAes128(
        data: ByteArray,
        seg: HlsSegment,
        userAgent: String,
        referer: String,
        cookies: String
    ): ByteArray {
        val keyUrl = seg.keyUrl ?: return data
        val keyBytes = keyCache[keyUrl] ?: downloadBytes(keyUrl, userAgent, referer, cookies, null).also {
            if (it.size == 16) keyCache[keyUrl] = it
        }
        if (keyBytes.size != 16) return data

        val ivBytes = if (!seg.ivHex.isNullOrBlank()) {
            hexTo16Bytes(seg.ivHex)
        } else {
            ByteBuffer.allocate(16).apply {
                putLong(0L)
                putLong(seg.mediaSequence)
            }.array()
        }

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(data)
    }

    private fun hexTo16Bytes(hex: String): ByteArray {
        val padded = hex.padStart(32, '0').takeLast(32)
        return ByteArray(16) { idx ->
            padded.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }

    private fun fetchText(url: String, userAgent: String, referer: String, cookies: String): String {
        val req = streamInspector.buildRequest(url, userAgent, referer, cookies).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Erro HTTP ${resp.code} ao baixar playlist")
            return resp.body?.string() ?: error("Playlist vazia")
        }
    }

    private fun downloadBytes(
        url: String,
        userAgent: String,
        referer: String,
        cookies: String,
        byteRange: Pair<Long, Long>?
    ): ByteArray {
        var lastErr: Throwable? = null
        repeat(2) {
            try {
                val reqBuilder = streamInspector.buildRequest(url, userAgent, referer, cookies).get()
                if (byteRange != null) {
                    reqBuilder.header("Range", "bytes=${byteRange.first}-${byteRange.second}")
                }
                okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) error("HTTP ${resp.code}")
                    return resp.body?.bytes() ?: ByteArray(0)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                lastErr = t
            }
        }
        throw lastErr ?: IllegalStateException("Falha no segmento")
    }

    private fun downloadBinaryToFile(
        url: String,
        dest: File,
        userAgent: String,
        referer: String,
        cookies: String,
        byteRange: Pair<Long, Long>?
    ) {
        val bytes = downloadBytes(url, userAgent, referer, cookies, byteRange)
        FileOutputStream(dest).use { it.write(bytes) }
    }

    @OptIn(UnstableApi::class)
    private suspend fun remuxTsToMp4(inputTs: File, outputMp4: File): Boolean = suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            try {
                var transformer: Transformer? = null
                val mediaItem = MediaItem.fromUri(Uri.fromFile(inputTs))
                val t = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            if (cont.isActive) cont.resume(false)
                        }
                    })
                    .build()
                transformer = t
                cont.invokeOnCancellation {
                    mainHandler.post { runCatching { transformer?.cancel() } }
                }
                t.start(mediaItem, outputMp4.absolutePath)
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(false)
            }
        }
    }

    private fun uniqueTargetFile(baseName: String, ext: String): File {
        var candidate = File(downloadsDir, "$baseName.$ext")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(downloadsDir, "${baseName}_$idx.$ext")
            idx++
        }
        return candidate
    }

    private fun extractDuration(file: File): Long {
        return runCatching {
            val r = MediaMetadataRetriever()
            r.setDataSource(file.absolutePath)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            r.release()
            dur
        }.getOrDefault(0L)
    }

    private fun resolveUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) return relative
        return runCatching { URL(URL(baseUrl), relative).toString() }.getOrDefault(relative)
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
}
