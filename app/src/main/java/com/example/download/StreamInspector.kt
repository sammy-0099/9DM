package com.example.download

import android.net.Uri
import com.example.data.db.DownloadFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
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
    val hasSeparateAudio: Boolean = false,
    val audioVariantUrl: String? = null,
    val userAgent: String = StreamInspector.DEFAULT_USER_AGENT,
    val referer: String = "",
    val cookies: String = ""
) {
    fun serializeHeadersJson(): String {
        val obj = JSONObject()
        if (userAgent.isNotBlank()) obj.put("userAgent", userAgent)
        if (referer.isNotBlank()) obj.put("referer", referer)
        if (cookies.isNotBlank()) obj.put("cookies", cookies)
        return obj.toString()
    }
}

class StreamInspector(private val client: OkHttpClient) {

    suspend fun inspect(
        rawUrl: String,
        userAgent: String = DEFAULT_USER_AGENT,
        referer: String = "",
        cookies: String = ""
    ): Result<StreamInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val url = rawUrl.trim()
            require(url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                "URL inválida. Use um link http:// ou https://"
            }

            val lowerNoQuery = url.substringBefore("?").lowercase(Locale.ROOT)
            val isLikelyM3u8 = lowerNoQuery.endsWith(".m3u8") ||
                lowerNoQuery.endsWith(".m3u") ||
                url.contains("m3u8", ignoreCase = true)

            var contentType = ""
            var contentLength = -1L
            var acceptRanges = false
            var dispositionName: String? = null

            // Fast HEAD probe when not clearly M3U8
            if (!isLikelyM3u8) {
                runCatching {
                    val headReq = buildRequest(url, userAgent, referer, cookies).head().build()
                    client.newCall(headReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                            contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                            acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                            dispositionName = parseContentDisposition(resp.header("Content-Disposition"))
                        }
                    }
                }
            }

            val looksHlsByHeader = contentType.contains("mpegurl") || contentType.contains("m3u8")
            val mightBePlaylistByLength = contentLength in 1L..524_288L && !contentType.startsWith("video/") && !contentType.startsWith("audio/")

            if (isLikelyM3u8 || looksHlsByHeader || contentType.isBlank() || mightBePlaylistByLength) {
                val getReq = buildRequest(url, userAgent, referer, cookies).get().build()
                client.newCall(getReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Erro HTTP ${resp.code}: não foi possível acessar o link")
                    }
                    val finalUrl = resp.request.url.toString()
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
                        // Safe peek up to 512 KB without ever throwing EOFException on small playlists
                        val peekSource = source.peek()
                        val buffer = Buffer()
                        val maxPeek = 512L * 1024L
                        while (buffer.size < maxPeek) {
                            val read = peekSource.read(buffer, 8192L)
                            if (read == -1L) break
                        }
                        val textSample = buffer.readUtf8()

                        if (textSample.trimStart().startsWith("#EXTM3U") ||
                            looksHlsByHeader ||
                            respType.contains("mpegurl") ||
                            (isLikelyM3u8 && textSample.contains("#EXTINF", ignoreCase = true))
                        ) {
                            val fullPlaylist = if (textSample.length < 500_000) textSample else body.string()
                            val parsed = parseHlsPlaylist(finalUrl, fullPlaylist)
                            val title = sanitizeTitle(
                                (dispositionName ?: extractFileNameFromUrl(finalUrl, "video_hls"))
                                    .removeSuffix(".m3u8")
                                    .removeSuffix(".m3u")
                            )
                            return@runCatching StreamInspectionResult(
                                normalizedUrl = finalUrl,
                                suggestedTitle = title,
                                format = DownloadFormat.HLS_M3U8,
                                mimeType = "application/x-mpegURL",
                                contentLength = -1L,
                                supportsRange = true,
                                hlsVariants = parsed.variants,
                                hasSeparateAudio = parsed.audioUrl != null,
                                audioVariantUrl = parsed.audioUrl,
                                userAgent = userAgent,
                                referer = referer,
                                cookies = cookies
                            )
                        }
                    }
                }
            }

            // Otherwise treat as direct MP4 / video / audio download
            val isAudio = contentType.startsWith("audio/") ||
                lowerNoQuery.endsWith(".mp3") ||
                lowerNoQuery.endsWith(".m4a") ||
                lowerNoQuery.endsWith(".aac") ||
                lowerNoQuery.endsWith(".flac") ||
                lowerNoQuery.endsWith(".ogg") ||
                lowerNoQuery.endsWith(".wav")

            val format = if (isAudio) DownloadFormat.AUDIO else DownloadFormat.MP4
            val fallbackExt = when {
                lowerNoQuery.endsWith(".mp3") -> "mp3"
                lowerNoQuery.endsWith(".m4a") -> "m4a"
                lowerNoQuery.endsWith(".aac") -> "aac"
                lowerNoQuery.endsWith(".mkv") -> "mkv"
                lowerNoQuery.endsWith(".webm") -> "webm"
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
                supportsRange = acceptRanges,
                userAgent = userAgent,
                referer = referer,
                cookies = cookies
            )
        }
    }

    private data class ParsedHlsMaster(
        val variants: List<HlsQualityVariant>,
        val audioUrl: String?
    )

    private fun parseHlsPlaylist(baseUrl: String, content: String): ParsedHlsMaster {
        val lines = content.lines().map { it.trim() }
        val variants = mutableListOf<HlsQualityVariant>()
        var audioUrl: String? = null
        var segmentCount = 0
        var totalDurationSec = 0.0

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXTINF:")) {
                segmentCount++
                val sec = line.removePrefix("#EXTINF:").substringBefore(",").toDoubleOrNull() ?: 0.0
                totalDurationSec += sec
            } else if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                val uriMatch = Regex("URI=\"([^\"]+)\"").find(line)
                if (uriMatch != null && audioUrl == null) {
                    audioUrl = resolveUrl(baseUrl, uriMatch.groupValues[1])
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                val bandwidth = Regex("(?:AVERAGE-)?BANDWIDTH=(\\d+)").findAll(attrs)
                    .mapNotNull { it.groupValues[1].toIntOrNull() }
                    .maxOrNull() ?: 0
                val resMatch = Regex("RESOLUTION=(\\d+)x(\\d+)").find(attrs)
                val width = resMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val height = resMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
                val nameAttr = Regex("NAME=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1)
                val fps = Regex("FRAME-RATE=([\\d.]+)").find(attrs)?.groupValues?.get(1)?.toFloatOrNull()

                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) {
                    j++
                }
                if (j < lines.size) {
                    val resolvedUrl = resolveUrl(baseUrl, lines[j])
                    val qualityTag = when {
                        height >= 2160 -> "${height}p 4K"
                        height >= 1080 -> "${height}p Full HD"
                        height >= 720 -> "${height}p HD"
                        height > 0 -> "${height}p"
                        !nameAttr.isNullOrBlank() -> nameAttr
                        bandwidth > 0 -> "${bandwidth / 1000} kbps"
                        else -> "Stream"
                    }
                    val fpsTag = if (fps != null && fps > 35f) "${fps.toInt()}fps" else ""
                    val bwTag = if (bandwidth > 0) String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000f) else ""
                    val label = listOf(qualityTag, fpsTag, bwTag).filter { it.isNotBlank() }.joinToString(" • ")

                    variants += HlsQualityVariant(
                        id = "v_${variants.size}_${height}_${bandwidth}",
                        label = label,
                        resolution = if (height > 0) "${height}p" else if (bandwidth > 0) "${bandwidth / 1000}k" else "Auto",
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

        val sorted = variants.distinctBy { it.url }
            .sortedWith(compareByDescending<HlsQualityVariant> { it.height }.thenByDescending { it.bandwidth })

        return if (sorted.isNotEmpty()) {
            ParsedHlsMaster(sorted, audioUrl)
        } else {
            val durMin = (totalDurationSec / 60.0).toInt()
            val durSec = (totalDurationSec % 60.0).toInt()
            val infoParts = mutableListOf("Qualidade Única (HLS)")
            if (segmentCount > 0) infoParts += "$segmentCount partes"
            if (totalDurationSec >= 1.0) infoParts += String.format(Locale.US, "%02d:%02d", durMin, durSec)
            ParsedHlsMaster(
                variants = listOf(
                    HlsQualityVariant(
                        id = "v_default",
                        label = infoParts.joinToString(" • "),
                        resolution = "HLS",
                        width = 0,
                        height = 0,
                        bandwidth = 0,
                        url = baseUrl
                    )
                ),
                audioUrl = audioUrl
            )
        }
    }

    private fun resolveUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", ignoreCase = true) || relative.startsWith("https://", ignoreCase = true)) {
            return relative
        }
        return runCatching { URL(URL(baseUrl), relative).toString() }.getOrDefault(relative)
    }

    fun buildRequest(
        url: String,
        userAgent: String = DEFAULT_USER_AGENT,
        referer: String = "",
        cookies: String = ""
    ): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { DEFAULT_USER_AGENT })
            .header("Accept", "*/*")
        if (referer.isNotBlank()) {
            val ref = referer.trim()
            builder.header("Referer", ref)
            runCatching {
                val u = URL(ref)
                builder.header("Origin", "${u.protocol}://${u.host}${if (u.port > 0) ":${u.port}" else ""}")
            }
        }
        if (cookies.isNotBlank()) {
            builder.header("Cookie", cookies.trim())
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
