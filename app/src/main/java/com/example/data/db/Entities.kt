package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadFormat {
    MP4,
    HLS_M3U8,
    AUDIO
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class MediaType {
    AUDIO,
    VIDEO
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val format: DownloadFormat,
    val status: DownloadStatus,
    val qualityLabel: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val progressPercent: Float = 0f,
    val speedBytesPerSec: Long = 0L,
    val localFilePath: String? = null,
    val media3RequestId: String? = null,
    val streamKeysSerialized: String? = null,
    val mimeType: String = "video/mp4",
    val headersJson: String = "",
    val errorMessage: String? = null,
    val durationMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "local_media")
data class LocalMediaEntity(
    @PrimaryKey val uriString: String,
    val title: String,
    val artist: String = "Desconhecido",
    val album: String = "",
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val mimeType: String = "",
    val mediaType: MediaType,
    val folderName: String = "Dispositivo",
    val folderTreeUri: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "connected_folders")
data class ConnectedFolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val itemCount: Int = 0,
    val lastScannedAt: Long = System.currentTimeMillis()
)
