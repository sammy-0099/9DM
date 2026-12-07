package com.example.download

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ZipArchiveHelper {

    suspend fun compressFilesToZip(
        files: List<File>,
        outputDir: File,
        archiveName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val valid = files.filter { it.exists() && it.isFile }
            require(valid.isNotEmpty()) { "Nenhum arquivo válido para compactar" }
            outputDir.mkdirs()

            val cleanName = archiveName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                .ifBlank { "pacote_9dm" }
                .let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }

            var target = File(outputDir, cleanName)
            var idx = 1
            while (target.exists()) {
                val stem = cleanName.removeSuffix(".zip")
                target = File(outputDir, "${stem}_$idx.zip")
                idx++
            }

            ZipOutputStream(BufferedOutputStream(FileOutputStream(target))).use { zos ->
                val buffer = ByteArray(32 * 1024)
                val usedNames = mutableSetOf<String>()
                for (file in valid) {
                    var entryName = file.name
                    var dup = 1
                    while (!usedNames.add(entryName)) {
                        entryName = "${file.nameWithoutExtension}_$dup.${file.extension}"
                        dup++
                    }
                    zos.putNextEntry(ZipEntry(entryName))
                    BufferedInputStream(FileInputStream(file)).use { bis ->
                        while (true) {
                            val read = bis.read(buffer)
                            if (read == -1) break
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()
                }
            }
            target
        }
    }

    suspend fun compressUrisToZip(
        context: Context,
        items: List<Pair<String, Uri>>,
        outputDir: File,
        archiveName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(items.isNotEmpty()) { "Selecione ao menos 1 arquivo" }
            outputDir.mkdirs()
            val cleanName = archiveName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                .ifBlank { "arquivos_9dm" }
                .let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }

            var target = File(outputDir, cleanName)
            var idx = 1
            while (target.exists()) {
                val stem = cleanName.removeSuffix(".zip")
                target = File(outputDir, "${stem}_$idx.zip")
                idx++
            }

            val resolver = context.contentResolver
            ZipOutputStream(BufferedOutputStream(FileOutputStream(target))).use { zos ->
                val buffer = ByteArray(32 * 1024)
                val usedNames = mutableSetOf<String>()
                for ((name, uri) in items) {
                    var entryName = name.ifBlank { "arquivo" }
                    var dup = 1
                    while (!usedNames.add(entryName)) {
                        val base = entryName.substringBeforeLast(".")
                        val ext = entryName.substringAfterLast(".", "")
                        entryName = if (ext.isNotBlank()) "${base}_$dup.$ext" else "${base}_$dup"
                        dup++
                    }
                    resolver.openInputStream(uri)?.use { input ->
                        zos.putNextEntry(ZipEntry(entryName))
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            zos.write(buffer, 0, read)
                        }
                        zos.closeEntry()
                    }
                }
            }
            target
        }
    }
}
