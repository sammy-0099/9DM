package com.example.download

import android.net.Uri
import com.example.data.db.DownloadFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

data class HlsQualityVariant(
    val id: String,
    val label: String,
    val resolution: String,
    val width: Int,
    val height: Int,
    val bandwidth: Int,
    val url: String
)

data class StreamInspectionResult(
    val normalizedUrl: String,
    val suggestedTitle: String,
    val format: DownloadFormat,
    val mimeType: String,
    val contentLength: Long,
    val supportsRange: Boolean,
    val hlsVariants: List<HlsQualityVariant> = emptyList(),
    val hasSeparateAudio: Boolean = false
)

class StreamInspector(private val client: OkHttpClient) {

    suspend fun inspect(
        rawUrl: String,
        userAgent: String = DEFAULT_USER_AGENT,
        referer: String = ""
    ): Result<StreamInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val url = rawUrl.trim()
            require(url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                "URL inválida. Use um link http:// ou https://"
            }

            val isLikelyM3u8 = url.substringBefore("?").lowercase(Locale.ROOT).endsWith(".m3u8")

            val headReq = buildRequest(url, userAgent, referer).head().build()
            var contentType = ""
            var contentLength = -1L
            var acceptRanges = false
            var dispositionName: String? = null

            runCatching {
                client.newCall(headReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                        contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                        dispositionName = parseContentDisposition(resp.header("Content-Disposition"))
                    }
                }
            }

            // If HEAD wasn't conclusive or if it's HLS/unknown, probe with GET (first bytes or playlist text)
            val looksHlsByHeader = contentType.contains("mpegurl") || contentType.contains("m3u8")
            if (isLikelyM3u8 || looksHlsByHeader || contentType.isBlank()) {
                val getReq = buildRequest(url, userAgent, referer).get().build()
                client.newCall(getReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Erro HTTP ${resp.code}: não foi possível acessar o link")
                    }
                    val respType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    if (contentType.isBlank()) contentType = respType
                    if (contentLength <= 0L) {
                        contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    }
                    if (!acceptRanges) {
                        acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                    }
                    if (dispositionName == null) {
                        dispositionName = parseContentDisposition(resp.header("Content-Disposition"))
                    }

                    val body = resp.body
                    val source = body?.source()
                    if (source != null) {
                        // Peek up to 256 KB to see if it's an M3U8 playlist
                        val peekBytes = source.peek().readByteString(minOf(256L * 1024L, Long.MAX_VALUE))
                        val textSample = peekBytes.utf8()
                        if (textSample.trimStart().startsWith("#EXTM3U") ||
                            isLikelyM3u8 ||
                            respType.contains("mpegurl")
                        ) {
                            val fullPlaylist = if (textSample.length < 256 * 1024) textSample else (body.string())
                            val parsed = parseHlsPlaylist(url, fullPlaylist)
                            val title = sanitizeTitle(dispositionName ?: extractFileNameFromUrl(url, "video_hls"))
                            return@runCatching StreamInspectionResult(
                                normalizedUrl = url,
                                suggestedTitle = title,
                                format = DownloadFormat.HLS_M3U8,
                                mimeType = "application/x-mpegURL",
                                contentLength = -1L,
                                supportsRange = true,
                                hlsVariants = parsed.first,
                                hasSeparateAudio = parsed.second
                            )
                        }
                    }
                }
            }

            // Otherwise treat as direct MP4 / video / audio download
            val pathLower = url.substringBefore("?").lowercase(Locale.ROOT)
            val isAudio = contentType.startsWith("audio/") ||
                pathLower.endsWith(".mp3") ||
                pathLower.endsWith(".m4a") ||
                pathLower.endsWith(".aac") ||
                pathLower.endsWith(".flac") ||
                pathLower.endsWith(".ogg") ||
                pathLower.endsWith(".wav")

            val format = if (isAudio) DownloadFormat.AUDIO else DownloadFormat.MP4
            val fallbackExt = when {
                pathLower.endsWith(".mp3") -> "mp3"
                pathLower.endsWith(".m4a") -> "m4a"
                pathLower.endsWith(".aac") -> "aac"
                pathLower.endsWith(".mkv") -> "mkv"
                pathLower.endsWith(".webm") -> "webm"
                isAudio -> "mp3"
                else -> "mp4"
            }
            val rawName = dispositionName ?: extractFileNameFromUrl(url, "video_9dm.$fallbackExt")
            val finalTitle = sanitizeTitle(rawName)
            val resolvedMime = when {
                contentType.isNotBlank() && !contentType.contains("octet-stream") -> contentType.substringBefore(";")
                isAudio -> "audio/mpeg"
                else -> "video/mp4"
            }

            StreamInspectionResult(
                normalizedUrl = url,
                suggestedTitle = finalTitle,
                format = format,
                mimeType = resolvedMime,
                contentLength = contentLength,
                supportsRange = acceptRanges
            )
        }
    }

    private fun parseHlsPlaylist(baseUrl: String, content: String): Pair<List<HlsQualityVariant>, Boolean> {
        val lines = content.lines().map { it.trim() }
        val variants = mutableListOf<HlsQualityVariant>()
        var hasSeparateAudio = false

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                hasSeparateAudio = true
            }
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                val bandwidth = Regex("BANDWIDTH=(\\d+)").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val resMatch = Regex("RESOLUTION=(\\d+)x(\\d+)").find(attrs)
                val width = resMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val height = resMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0

                // Find next non-comment URI line
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) {
                    j++
                }
                if (j < lines.size) {
                    val resolvedUrl = resolveUrl(baseUrl, lines[j])
                    val resLabel = if (height > 0) "${height}p" else if (bandwidth > 0) "${bandwidth / 1000} kbps" else "Stream"
                    val bwLabel = if (bandwidth > 0) String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000f) else ""
                    val label = listOf(resLabel, bwLabel).filter { it.isNotBlank() }.joinToString(" • ")
                    variants += HlsQualityVariant(
                        id = "v_${variants.size}_${height}_${bandwidth}",
                        label = label,
                        resolution = if (width > 0 && height > 0) "${width}x${height}" else resLabel,
                        width = width,
                        height = height,
                        bandwidth = bandwidth,
                        url = resolvedUrl
                    )
                    i = j
                }
            }
            i++
        }

        val sorted = variants.distinctBy { "${it.height}_${it.bandwidth}" }
            .sortedWith(compareByDescending<HlsQualityVariant> { it.height }.thenByDescending { it.bandwidth })

        return if (sorted.isNotEmpty()) {
            sorted to hasSeparateAudio
        } else {
            // Single media playlist directly
            listOf(
                HlsQualityVariant(
                    id = "v_default",
                    label = "Qualidade Padrão (HLS)",
                    resolution = "Auto",
                    width = 0,
                    height = 0,
                    bandwidth = 0,
                    url = baseUrl
                )
            ) to false
        }
    }

    private fun resolveUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", ignoreCase = true) || relative.startsWith("https://", ignoreCase = true)) {
            return relative
        }
        return runCatching { URL(URL(baseUrl), relative).toString() }.getOrDefault(relative)
    }

    private fun buildRequest(url: String, userAgent: String, referer: String): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { DEFAULT_USER_AGENT })
        if (referer.isNotBlank()) {
            builder.header("Referer", referer.trim())
        }
        return builder
    }

    private fun parseContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";]+)\"?").find(header)
        val raw = match?.groupValues?.get(1)?.trim() ?: return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    private fun extractFileNameFromUrl(url: String, fallback: String): String {
        val uri = Uri.parse(url)
        val last = uri.lastPathSegment?.substringBefore("?")?.trim().orEmpty()
        return if (last.isNotBlank() && last != "/") last else fallback
    }

    private fun sanitizeTitle(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "media_9dm" }
    }

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    }
}
