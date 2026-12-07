package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY completedAt DESC, createdAt DESC")
    fun observeCompleted(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING')")
    suspend fun getActiveOrQueued(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE format = 'HLS_M3U8'")
    suspend fun getAllHls(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DownloadEntity)

    @Update
    suspend fun update(item: DownloadEntity)

    @Query("UPDATE downloads SET title = :newTitle, localFilePath = :newPath WHERE id = :id")
    suspend fun updateRename(id: String, newTitle: String, newPath: String?)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)
}

@Dao
interface LocalMediaDao {
    @Query("SELECT * FROM local_media WHERE mediaType = :type ORDER BY title COLLATE NOCASE ASC")
    fun observeByType(type: MediaType): Flow<List<LocalMediaEntity>>

    @Query("SELECT * FROM local_media ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<LocalMediaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LocalMediaEntity>)

    @Query("DELETE FROM local_media WHERE uriString = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM local_media WHERE folderTreeUri = :treeUri")
    suspend fun deleteByFolder(treeUri: String)

    @Query("SELECT * FROM connected_folders ORDER BY lastScannedAt DESC")
    fun observeFolders(): Flow<List<ConnectedFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: ConnectedFolderEntity)

    @Query("DELETE FROM connected_folders WHERE treeUri = :treeUri")
    suspend fun deleteFolder(treeUri: String)
}
