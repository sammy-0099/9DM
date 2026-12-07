package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class NineDmTypeConverters {
    @TypeConverter
    fun fromDownloadFormat(value: DownloadFormat): String = value.name

    @TypeConverter
    fun toDownloadFormat(value: String): DownloadFormat = DownloadFormat.valueOf(value)

    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)

    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType = MediaType.valueOf(value)
}

@Database(
    entities = [DownloadEntity::class, LocalMediaEntity::class, ConnectedFolderEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(NineDmTypeConverters::class)
abstract class NineDmDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun localMediaDao(): LocalMediaDao

    companion object {
        @Volatile
        private var INSTANCE: NineDmDatabase? = null

        fun getInstance(context: Context): NineDmDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NineDmDatabase::class.java,
                    "ninedm.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
