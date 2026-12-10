package com.xrezt.vertexlauncher.downloader.engine

import android.system.Os
import com.xrezt.vertexlauncher.core.logging.LogBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RuntimeArchiveExtractor @Inject constructor(
    private val logBus: LogBus
) {
    suspend fun extractArchive(
        archiveFile: File,
        targetDir: File,
        onEntryExtracted: (String) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        targetDir.mkdirs()
        val canonicalTarget = targetDir.canonicalPath
        val lowerName = archiveFile.name.lowercase()

        when {
            lowerName.endsWith(".tar.xz") -> {
                FileInputStream(archiveFile).use { fis ->
                    BufferedInputStream(fis).use { bis ->
                        XZCompressorInputStream(bis).use { xz ->
                            TarArchiveInputStream(xz).use { tar ->
                                extractTarEntries(tar, targetDir, canonicalTarget, onEntryExtracted)
                            }
                        }
                    }
                }
            }
            lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") -> {
                FileInputStream(archiveFile).use { fis ->
                    BufferedInputStream(fis).use { bis ->
                        GzipCompressorInputStream(bis).use { gz ->
                            TarArchiveInputStream(gz).use { tar ->
                                extractTarEntries(tar, targetDir, canonicalTarget, onEntryExtracted)
                            }
                        }
                    }
                }
            }
            lowerName.endsWith(".zip") -> {
                extractZipEntries(archiveFile, targetDir, canonicalTarget, onEntryExtracted)
            }
            else -> throw IOException("Unsupported runtime archive format: ${archiveFile.name}")
        }

        ensureRuntimeExecutables(targetDir)
    }

    private fun extractTarEntries(
        tar: TarArchiveInputStream,
        targetDir: File,
        canonicalTarget: String,
        onEntryExtracted: (String) -> Unit
    ) {
        val buffer = ByteArray(16 * 1024)
        var entry = tar.nextEntry
        while (entry != null) {
            val outFile = File(targetDir, entry.name)
            if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                throw IOException("Blocked archive path traversal entry: ${entry.name}")
            }

            when {
                entry.isDirectory -> outFile.mkdirs()
                entry.isSymbolicLink -> {
                    outFile.parentFile?.mkdirs()
                    if (outFile.exists()) outFile.delete()
                    runCatching { Os.symlink(entry.linkName, outFile.absolutePath) }
                        .onFailure {
                            logBus.warn("Extractor", "Symlink skipped (${entry.name} -> ${entry.linkName}): ${it.message}")
                        }
                }
                else -> {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = tar.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                    val mode = entry.mode
                    if ((mode and 0b001_000_000) != 0) {
                        outFile.setExecutable(true, false)
                    }
                }
            }
            onEntryExtracted(entry.name)
            entry = tar.nextEntry
        }
    }

    private fun extractZipEntries(
        zipFile: File,
        targetDir: File,
        canonicalTarget: String,
        onEntryExtracted: (String) -> Unit
    ) {
        val buffer = ByteArray(16 * 1024)
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                    throw IOException("Blocked zip path traversal entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                }
                onEntryExtracted(entry.name)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    private fun ensureRuntimeExecutables(root: File) {
        root.walkTopDown().forEach { file ->
            if (!file.isFile) return@forEach
            val path = file.absolutePath
            if (path.contains("/bin/") ||
                file.name.endsWith(".so") ||
                file.name == "jspawnhelper" ||
                file.name == "jexec"
            ) {
                file.setExecutable(true, false)
            }
        }
    }
}
