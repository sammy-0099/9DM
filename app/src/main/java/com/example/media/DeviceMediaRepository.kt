package com.example.media

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.ConnectedFolderEntity
import com.example.data.db.LocalMediaDao
import com.example.data.db.LocalMediaEntity
import com.example.data.db.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Locale

class DeviceMediaRepository(
    private val context: Context,
    private val localMediaDao: LocalMediaDao
) {
    val deviceAudio: Flow<List<LocalMediaEntity>> = localMediaDao.observeByType(MediaType.AUDIO)
    val deviceVideos: Flow<List<LocalMediaEntity>> = localMediaDao.observeByType(MediaType.VIDEO)
    val connectedFolders: Flow<List<ConnectedFolderEntity>> = localMediaDao.observeFolders()

    suspend fun connectAndScanFolder(treeUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }

            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                ?: error("Não foi possível acessar a pasta selecionada")
            val folderName = rootDoc.name ?: "Pasta Conectada"

            val collected = mutableListOf<LocalMediaEntity>()
            scanDocumentTree(
                doc = rootDoc,
                folderName = folderName,
                treeUriString = treeUri.toString(),
                depth = 0,
                out = collected
            )

            localMediaDao.deleteByFolder(treeUri.toString())
            if (collected.isNotEmpty()) {
                localMediaDao.upsertAll(collected)
            }
            localMediaDao.upsertFolder(
                ConnectedFolderEntity(
                    treeUri = treeUri.toString(),
                    displayName = folderName,
                    itemCount = collected.size,
                    lastScannedAt = System.currentTimeMillis()
                )
            )
            collected.size
        }
    }

    suspend fun rescanAllFolders(): Int = withContext(Dispatchers.IO) {
        var total = 0
        val persisted = context.contentResolver.persistedUriPermissions
        for (perm in persisted) {
            if (perm.isReadPermission) {
                connectAndScanFolder(perm.uri).onSuccess { total += it }
            }
        }
        total
    }

    suspend fun removeConnectedFolder(folder: ConnectedFolderEntity) = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(folder.treeUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        localMediaDao.deleteByFolder(folder.treeUri)
        localMediaDao.deleteFolder(folder.treeUri)
    }

    suspend fun importPickedUris(uris: List<Uri>, sourceLabel: String = "Importados"): Int = withContext(Dispatchers.IO) {
        val entities = mutableListOf<LocalMediaEntity>()
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val entity = extractEntityFromUri(uri, sourceLabel, folderTreeUri = null)
            if (entity != null) {
                entities += entity
            }
        }
        if (entities.isNotEmpty()) {
            localMediaDao.upsertAll(entities)
        }
        entities.size
    }

    suspend fun removeMediaItem(uriString: String) {
        localMediaDao.deleteByUri(uriString)
    }

    suspend fun loadArtworkOrThumbnail(uriString: String, isVideo: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, Uri.parse(uriString))
            val bitmap = if (isVideo) {
                retriever.getFrameAtTime(1_500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
            } else {
                retriever.embeddedPicture?.let { bytes ->
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
            retriever.release()
            bitmap
        }.getOrNull()
    }

    private fun scanDocumentTree(
        doc: DocumentFile,
        folderName: String,
        treeUriString: String,
        depth: Int,
        out: MutableList<LocalMediaEntity>
    ) {
        if (depth > 4 || out.size >= 500) return
        val children = runCatching { doc.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (out.size >= 500) break
            if (child.isDirectory) {
                scanDocumentTree(
                    doc = child,
                    folderName = child.name ?: folderName,
                    treeUriString = treeUriString,
                    depth = depth + 1,
                    out = out
                )
            } else if (child.isFile) {
                val name = child.name.orEmpty()
                val mime = child.type.orEmpty().lowercase(Locale.ROOT)
                val mediaType = classifyMediaType(name, mime) ?: continue
                val entity = extractEntityFromDoc(child, mediaType, folderName, treeUriString)
                out += entity
            }
        }
    }

    private fun extractEntityFromDoc(
        doc: DocumentFile,
        mediaType: MediaType,
        folderName: String,
        treeUriString: String
    ): LocalMediaEntity {
        val rawName = doc.name ?: "Mídia"
        var title = rawName.substringBeforeLast(".").ifBlank { rawName }
        var artist = if (mediaType == MediaType.AUDIO) "Artista desconhecido" else folderName
        var album = ""
        var duration = 0L

        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, doc.uri)
            val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val metaAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val metaDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()

            if (!metaTitle.isNullOrBlank()) title = metaTitle.trim()
            if (!metaArtist.isNullOrBlank()) artist = metaArtist.trim()
            if (!metaAlbum.isNullOrBlank()) album = metaAlbum.trim()
            if (metaDuration != null) duration = metaDuration
            retriever.release()
        }

        return LocalMediaEntity(
            uriString = doc.uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = duration,
            sizeBytes = doc.length(),
            mimeType = doc.type ?: if (mediaType == MediaType.AUDIO) "audio/*" else "video/*",
            mediaType = mediaType,
            folderName = folderName,
            folderTreeUri = treeUriString
        )
    }

    private fun extractEntityFromUri(
        uri: Uri,
        folderName: String,
        folderTreeUri: String?
    ): LocalMediaEntity? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        var displayName = uri.lastPathSegment ?: "Mídia"
        var size = 0L

        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                }
            }
        }

        val mediaType = classifyMediaType(displayName, mime) ?: return null
        var title = displayName.substringBeforeLast(".").ifBlank { displayName }
        var artist = if (mediaType == MediaType.AUDIO) "Artista desconhecido" else folderName
        var album = ""
        var duration = 0L

        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val metaAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val metaDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()

            if (!metaTitle.isNullOrBlank()) title = metaTitle.trim()
            if (!metaArtist.isNullOrBlank()) artist = metaArtist.trim()
            if (!metaAlbum.isNullOrBlank()) album = metaAlbum.trim()
            if (metaDuration != null) duration = metaDuration
            retriever.release()
        }

        return LocalMediaEntity(
            uriString = uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = duration,
            sizeBytes = size,
            mimeType = mime.ifBlank { if (mediaType == MediaType.AUDIO) "audio/*" else "video/*" },
            mediaType = mediaType,
            folderName = folderName,
            folderTreeUri = folderTreeUri
        )
    }

    private fun classifyMediaType(fileName: String, mimeType: String): MediaType? {
        val ext = fileName.substringAfterLast(".", "").lowercase(Locale.ROOT)
        return when {
            mimeType.startsWith("audio/") || ext in AUDIO_EXTS -> MediaType.AUDIO
            mimeType.startsWith("video/") || ext in VIDEO_EXTS -> MediaType.VIDEO
            else -> null
        }
    }

    companion object {
        private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "amr")
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts")
    }
}
