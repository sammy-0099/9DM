package com.example.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

sealed class ExportState {
    data class InProgress(val progressPercent: Int) : ExportState()
    data class Success(val message: String, val outputFile: File? = null) : ExportState()
    data class Error(val message: String) : ExportState()
}

class MediaExporter(
    private val context: Context,
    private val media3DownloadHub: Media3DownloadHub
) {
    fun getShareUri(file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun shareFile(file: File, mimeType: String) {
        val uri = getShareUri(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "video/mp4" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Compartilhar mídia").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    suspend fun exportDirectFileToPublicDownloads(item: DownloadEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val sourcePath = item.localFilePath ?: error("Arquivo local não encontrado")
            val sourceFile = File(sourcePath)
            require(sourceFile.exists()) { "Arquivo não existe no armazenamento" }

            val fileName = sanitizeOutputFileName(item.title, item.format)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, item.mimeType.ifBlank { "video/mp4" })
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/9DM")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val destUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Não foi possível criar arquivo na pasta Downloads")

                resolver.openOutputStream(destUri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: error("Falha ao abrir destino na pasta Downloads")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(destUri, values, null, null)
                "Salvo em Downloads/9DM/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "9DM"
                ).apply { mkdirs() }
                val destFile = File(publicDir, fileName)
                sourceFile.copyTo(destFile, overwrite = true)
                "Salvo em Downloads/9DM/$fileName"
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun exportHlsToMp4(item: DownloadEntity, outputDir: File): Flow<ExportState> = callbackFlow {
        val mainHandler = Handler(Looper.getMainLooper())
        val baseName = item.title.substringBeforeLast(".").replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "video_hls" }
        val outputFile = File(outputDir, "${baseName}_9dm.mp4")
        if (outputFile.exists()) outputFile.delete()

        var transformer: Transformer? = null
        var cancelled = false

        mainHandler.post {
            try {
                val mediaItem: MediaItem = media3DownloadHub.buildMediaItemForHls(item.url, item.media3RequestId)
                val t = Transformer.Builder(context)
                    .setAssetLoaderFactory(
                        androidx.media3.transformer.ExoPlayerAssetLoader.Factory(
                            context,
                            androidx.media3.transformer.DefaultDecoderFactory.Builder(context).build(),
                            androidx.media3.common.util.Clock.DEFAULT,
                            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context)
                                .setDataSourceFactory(media3DownloadHub.cacheDataSourceFactory)
                        )
                    )
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            trySend(ExportState.Success("MP4 exportado: ${outputFile.name}", outputFile))
                            close()
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            trySend(ExportState.Error("Falha ao converter HLS: ${exportException.localizedMessage ?: "Erro"}"))
                            close()
                        }
                    })
                    .build()

                transformer = t
                t.start(mediaItem, outputFile.absolutePath)

                val holder = ProgressHolder()
                val progressRunnable = object : Runnable {
                    override fun run() {
                        if (cancelled) return
                        val state = t.getProgress(holder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            trySend(ExportState.InProgress(holder.progress))
                        }
                        if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                            mainHandler.postDelayed(this, 300)
                        }
                    }
                }
                mainHandler.post(progressRunnable)
            } catch (e: Throwable) {
                trySend(ExportState.Error("Erro ao iniciar conversão: ${e.localizedMessage}"))
                close()
            }
        }

        awaitClose {
            cancelled = true
            mainHandler.post { runCatching { transformer?.cancel() } }
        }
    }

    private fun sanitizeOutputFileName(title: String, format: DownloadFormat): String {
        val clean = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "media_9dm" }
        val hasExt = clean.contains(".") && clean.substringAfterLast(".").length in 2..5
        return if (hasExt) clean else when (format) {
            DownloadFormat.AUDIO -> "$clean.mp3"
            else -> "$clean.mp4"
        }
    }
}
