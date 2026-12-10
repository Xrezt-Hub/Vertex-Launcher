package com.xrezt.vertexlauncher.downloader.engine

import com.xrezt.vertexlauncher.core.logging.LogBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadTask(
    val url: String,
    val destination: File,
    val expectedSha1: String? = null,
    val expectedSize: Long = -1L,
    val label: String = destination.name
)

data class DownloadBatchProgress(
    val completedFiles: Int,
    val totalFiles: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val currentFileLabel: String
) {
    val fraction: Float
        get() = when {
            totalFiles <= 0 -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> (completedFiles.toFloat() / totalFiles.toFloat()).coerceIn(0f, 1f)
        }
}

@Singleton
class ParallelFileDownloader @Inject constructor(
    private val httpClient: OkHttpClient,
    private val logBus: LogBus
) {
    suspend fun downloadSingle(
        task: DownloadTask,
        maxRetries: Int = 3,
        onBytesAdvanced: (Long) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        if (Sha1Verifier.verify(task.destination, task.expectedSha1)) {
            if (task.expectedSize > 0L) onBytesAdvanced(task.expectedSize)
            return@withContext task.destination
        }

        task.destination.parentFile?.mkdirs()
        val partFile = File(task.destination.parentFile, "${task.destination.name}.part")
        var lastError: Throwable? = null

        for (attempt in 1..maxRetries) {
            try {
                downloadWithResume(task, partFile, onBytesAdvanced)
                if (!task.expectedSha1.isNullOrBlank() && !Sha1Verifier.verify(partFile, task.expectedSha1)) {
                    partFile.delete()
                    throw IOException("SHA-1 checksum mismatch for ${task.label}")
                }
                if (task.destination.exists()) {
                    task.destination.delete()
                }
                if (!partFile.renameTo(task.destination)) {
                    partFile.copyTo(task.destination, overwrite = true)
                    partFile.delete()
                }
                return@withContext task.destination
            } catch (ex: Exception) {
                lastError = ex
                logBus.warn(
                    "Downloader",
                    "Attempt $attempt/$maxRetries failed for ${task.label}: ${ex.message}"
                )
                if (attempt < maxRetries) {
                    delay(500L * attempt)
                }
            }
        }

        throw IOException("Failed to download ${task.label} after $maxRetries attempts", lastError)
    }

    suspend fun downloadBatch(
        tasks: List<DownloadTask>,
        concurrency: Int = 6,
        onProgress: (DownloadBatchProgress) -> Unit = {}
    ) = coroutineScope {
        if (tasks.isEmpty()) return@coroutineScope

        val semaphore = Semaphore(concurrency.coerceIn(1, 12))
        val completed = AtomicInteger(0)
        val totalFiles = tasks.size
        val totalBytes = tasks.sumOf { it.expectedSize.coerceAtLeast(0L) }
        val downloadedBytes = AtomicLong(0L)

        tasks.map { task ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    downloadSingle(task) { delta ->
                        val soFar = downloadedBytes.addAndGet(delta)
                        onProgress(
                            DownloadBatchProgress(
                                completedFiles = completed.get(),
                                totalFiles = totalFiles,
                                downloadedBytes = soFar,
                                totalBytes = totalBytes,
                                currentFileLabel = task.label
                            )
                        )
                    }
                    val doneCount = completed.incrementAndGet()
                    onProgress(
                        DownloadBatchProgress(
                            completedFiles = doneCount,
                            totalFiles = totalFiles,
                            downloadedBytes = downloadedBytes.get(),
                            totalBytes = totalBytes,
                            currentFileLabel = task.label
                        )
                    )
                }
            }
        }.awaitAll()
    }

    private fun downloadWithResume(
        task: DownloadTask,
        partFile: File,
        onBytesAdvanced: (Long) -> Unit
    ) {
        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val requestBuilder = Request.Builder().url(task.url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            val append = response.code == 206 && existingBytes > 0L
            if (response.code == 416) {
                return
            }
            if (!response.isSuccessful) {
                if (existingBytes > 0L) {
                    partFile.delete()
                }
                throw IOException("HTTP ${response.code} downloading ${task.url}")
            }

            if (append) {
                onBytesAdvanced(existingBytes)
            } else if (existingBytes > 0L) {
                partFile.delete()
            }

            val body = response.body ?: throw IOException("Empty response body for ${task.url}")
            body.byteStream().use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        onBytesAdvanced(read.toLong())
                    }
                    output.flush()
                }
            }
        }
    }
}
