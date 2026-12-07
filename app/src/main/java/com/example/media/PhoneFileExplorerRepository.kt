package com.example.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

enum class ExplorerCategory(val label: String) {
    ALL("Todos"),
    VIDEO("Vídeos"),
    AUDIO("Músicas"),
    IMAGE("Imagens"),
    DOCS("Docs"),
    ARCHIVE("ZIP/APK")
}

data class PhoneExplorerEntry(
    val uriString: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String,
    val category: ExplorerCategory
)

data class ExplorerBreadcrumb(
    val uriString: String,
    val title: String
)

class PhoneFileExplorerRepository(private val context: Context) {

    fun listPersistedRoots(): List<ExplorerBreadcrumb> {
        return context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .mapNotNull { perm ->
                val doc = DocumentFile.fromTreeUri(context, perm.uri) ?: return@mapNotNull null
                ExplorerBreadcrumb(
                    uriString = perm.uri.toString(),
                    title = doc.name ?: "Armazenamento"
                )
            }
    }

    suspend fun connectRoot(treeUri: Uri): Result<ExplorerBreadcrumb> = withContext(Dispatchers.IO) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
                .onFailure {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
            val doc = DocumentFile.fromTreeUri(context, treeUri)
                ?: error("Não foi possível acessar a pasta")
            ExplorerBreadcrumb(treeUri.toString(), doc.name ?: "Armazenamento")
        }
    }

    suspend fun disconnectRoot(treeUriString: String) = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    suspend fun listDirectory(folderUriString: String): Result<List<PhoneExplorerEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(folderUriString)
            val doc = DocumentFile.fromTreeUri(context, uri)
                ?: DocumentFile.fromSingleUri(context, uri)
                ?: error("Diretório indisponível")

            doc.listFiles().map { child ->
                val name = child.name ?: "Sem nome"
                val mime = child.type.orEmpty().lowercase(Locale.ROOT)
                val isDir = child.isDirectory
                PhoneExplorerEntry(
                    uriString = child.uri.toString(),
                    name = name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else child.length(),
                    lastModified = child.lastModified(),
                    mimeType = mime,
                    category = if (isDir) ExplorerCategory.ALL else classify(name, mime)
                )
            }.sortedWith(compareByDescending<PhoneExplorerEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
        }
    }

    suspend fun createFolder(parentUriString: String, folderName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = DocumentFile.fromTreeUri(context, Uri.parse(parentUriString))
                ?: error("Pasta atual não encontrada")
            doc.createDirectory(folderName.trim()) ?: error("Sem permissão de escrita nesta pasta")
            Unit
        }
    }

    suspend fun renameEntry(entryUriString: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(entryUriString)
            val doc = DocumentFile.fromSingleUri(context, uri)
                ?: DocumentFile.fromTreeUri(context, uri)
                ?: error("Arquivo não encontrado")
            check(doc.renameTo(newName.trim())) { "Não foi possível renomear (pasta somente leitura)" }
        }
    }

    suspend fun deleteEntry(entryUriString: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(entryUriString)
            val doc = DocumentFile.fromSingleUri(context, uri)
                ?: DocumentFile.fromTreeUri(context, uri)
                ?: error("Arquivo não encontrado")
            check(doc.delete()) { "Não foi possível excluir" }
        }
    }

    fun openExternally(entry: PhoneExplorerEntry) {
        val uri = Uri.parse(entry.uriString)
        val mime = entry.mimeType.ifBlank { "*/*" }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Abrir arquivo").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun shareEntry(entry: PhoneExplorerEntry) {
        val uri = Uri.parse(entry.uriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = entry.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Compartilhar").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun classify(name: String, mime: String): ExplorerCategory {
        val ext = name.substringAfterLast(".", "").lowercase(Locale.ROOT)
        return when {
            mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts") ->
                ExplorerCategory.VIDEO
            mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "flac", "ogg", "wav", "opus") ->
                ExplorerCategory.AUDIO
            mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic") ->
                ExplorerCategory.IMAGE
            ext in setOf("zip", "rar", "7z", "tar", "gz", "apk", "aab") ->
                ExplorerCategory.ARCHIVE
            mime.startsWith("text/") || mime.contains("pdf") || mime.contains("document") ||
                ext in setOf("pdf", "doc", "docx", "txt", "xls", "xlsx", "ppt", "csv", "json", "xml") ->
                ExplorerCategory.DOCS
            else -> ExplorerCategory.ALL
        }
    }
}
