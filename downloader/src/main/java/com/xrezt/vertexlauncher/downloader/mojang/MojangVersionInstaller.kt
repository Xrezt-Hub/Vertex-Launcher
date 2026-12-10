package com.xrezt.vertexlauncher.downloader.mojang

import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import com.xrezt.vertexlauncher.downloader.engine.DownloadBatchProgress
import com.xrezt.vertexlauncher.downloader.engine.DownloadTask
import com.xrezt.vertexlauncher.downloader.engine.ParallelFileDownloader
import com.xrezt.vertexlauncher.downloader.model.MavenCoordinateResolver
import com.xrezt.vertexlauncher.downloader.model.MojangArguments
import com.xrezt.vertexlauncher.downloader.model.MojangAssetIndexFile
import com.xrezt.vertexlauncher.downloader.model.MojangVersionDetail
import com.xrezt.vertexlauncher.downloader.model.MojangVersionManifest
import com.xrezt.vertexlauncher.downloader.model.MojangVersionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MojangVersionInstaller @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
    private val paths: LauncherPaths,
    private val downloader: ParallelFileDownloader,
    private val logBus: LogBus
) {
    companion object {
        private const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        private const val RESOURCES_BASE_URL = "https://resources.download.minecraft.net"
        private const val LIBRARIES_BASE_URL = "https://libraries.minecraft.net/"
    }

    @Volatile
    private var cachedManifest: MojangVersionManifest? = null

    suspend fun fetchVersionManifest(forceRefresh: Boolean = false): MojangVersionManifest =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cachedManifest?.let { return@withContext it }
            }

            val cacheFile = File(paths.versionsDir, "version_manifest_v2.json")
            try {
                val request = Request.Builder().url(MANIFEST_URL).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Mojang manifest fetch failed (HTTP ${response.code})")
                    }
                    cacheFile.writeText(body)
                    val manifest = json.decodeFromString<MojangVersionManifest>(body)
                    cachedManifest = manifest
                    return@withContext manifest
                }
            } catch (ex: Exception) {
                if (cacheFile.exists()) {
                    logBus.warn("Installer", "Offline or manifest error (${ex.message}); using cached Mojang manifest.")
                    val fallback = json.decodeFromString<MojangVersionManifest>(cacheFile.readText())
                    cachedManifest = fallback
                    return@withContext fallback
                }
                throw ex
            }
        }

    suspend fun installVanillaVersion(
        versionId: String,
        onStage: (String, Float) -> Unit = { _, _ -> }
    ): MojangVersionDetail = withContext(Dispatchers.IO) {
        onStage("Fetching Mojang version manifest...", 0.05f)
        val manifest = fetchVersionManifest()
        val summary: MojangVersionSummary = manifest.versions.firstOrNull { it.id == versionId }
            ?: throw IOException("Minecraft version '$versionId' not found in Mojang manifest.")

        val versionDir = paths.versionDir(versionId)
        val versionJsonFile = File(versionDir, "$versionId.json")

        onStage("Downloading $versionId metadata...", 0.10f)
        downloader.downloadSingle(
            DownloadTask(
                url = summary.url,
                destination = versionJsonFile,
                expectedSha1 = summary.sha1.takeIf { it.isNotBlank() },
                label = "$versionId.json"
            )
        )

        val detail = json.decodeFromString<MojangVersionDetail>(versionJsonFile.readText())
        val downloadTasks = mutableListOf<DownloadTask>()

        detail.downloads?.client?.let { client ->
            if (client.url.isNotBlank()) {
                downloadTasks += DownloadTask(
                    url = client.url,
                    destination = File(versionDir, "$versionId.jar"),
                    expectedSha1 = client.sha1.takeIf { it.isNotBlank() },
                    expectedSize = client.size,
                    label = "$versionId.jar"
                )
            }
        }

        for (lib in detail.libraries) {
            if (!MavenCoordinateResolver.isLibraryAllowedOnAndroidLinux(lib.rules)) continue
            val artifact = lib.downloads?.artifact
            if (artifact != null && artifact.url.isNotBlank()) {
                val relPath = artifact.path ?: MavenCoordinateResolver.toRelativePath(lib.name)
                downloadTasks += DownloadTask(
                    url = artifact.url,
                    destination = File(paths.librariesDir, relPath),
                    expectedSha1 = artifact.sha1.takeIf { it.isNotBlank() },
                    expectedSize = artifact.size,
                    label = relPath.substringAfterLast('/')
                )
            } else {
                val relPath = MavenCoordinateResolver.toRelativePath(lib.name)
                val baseUrl = (lib.url ?: LIBRARIES_BASE_URL).trimEnd('/') + "/"
                downloadTasks += DownloadTask(
                    url = baseUrl + relPath,
                    destination = File(paths.librariesDir, relPath),
                    label = relPath.substringAfterLast('/')
                )
            }
        }

        detail.assetIndex?.let { assetIndexRef ->
            onStage("Fetching asset index ${assetIndexRef.id}...", 0.15f)
            val indexFile = File(paths.assetsDir, "indexes/${assetIndexRef.id}.json")
            downloader.downloadSingle(
                DownloadTask(
                    url = assetIndexRef.url,
                    destination = indexFile,
                    expectedSha1 = assetIndexRef.sha1.takeIf { it.isNotBlank() },
                    expectedSize = assetIndexRef.size,
                    label = "${assetIndexRef.id}.json"
                )
            )
            val assetIndex = json.decodeFromString<MojangAssetIndexFile>(indexFile.readText())
            for ((assetName, obj) in assetIndex.objects) {
                val prefix = obj.hash.take(2)
                val assetDest = File(paths.assetsDir, "objects/$prefix/${obj.hash}")
                downloadTasks += DownloadTask(
                    url = "$RESOURCES_BASE_URL/$prefix/${obj.hash}",
                    destination = assetDest,
                    expectedSha1 = obj.hash,
                    expectedSize = obj.size,
                    label = assetName.substringAfterLast('/')
                )
            }
        }

        logBus.info("Installer", "Queued ${downloadTasks.size} verified files for Minecraft $versionId.")
        downloader.downloadBatch(downloadTasks, concurrency = 8) { progress: DownloadBatchProgress ->
            val scaled = 0.18f + (progress.fraction * 0.80f)
            onStage(
                "Downloading (${progress.completedFiles}/${progress.totalFiles}): ${progress.currentFileLabel}",
                scaled
            )
        }

        onStage("Verified Minecraft $versionId installation", 1.0f)
        detail
    }

    fun resolveMergedVersionDetail(versionId: String): MojangVersionDetail {
        val file = File(paths.versionDir(versionId), "$versionId.json")
        if (!file.exists()) {
            throw IOException("Version metadata missing: ${file.absolutePath}")
        }
        val child = json.decodeFromString<MojangVersionDetail>(file.readText())
        val parentId = child.inheritsFrom ?: return child
        val parent = resolveMergedVersionDetail(parentId)

        val mergedGameArgs = parent.arguments?.game.orEmpty() + child.arguments?.game.orEmpty()
        val mergedJvmArgs = parent.arguments?.jvm.orEmpty() + child.arguments?.jvm.orEmpty()

        return parent.copy(
            id = child.id,
            inheritsFrom = parent.id,
            mainClass = child.mainClass.ifBlank { parent.mainClass },
            minecraftArguments = child.minecraftArguments ?: parent.minecraftArguments,
            arguments = if (mergedGameArgs.isNotEmpty() || mergedJvmArgs.isNotEmpty()) {
                MojangArguments(game = mergedGameArgs, jvm = mergedJvmArgs)
            } else {
                parent.arguments
            },
            javaVersion = child.javaVersion ?: parent.javaVersion,
            libraries = child.libraries + parent.libraries
        )
    }

    fun resolveClientJarFile(detail: MojangVersionDetail): File {
        val ownJar = File(paths.versionDir(detail.id), "${detail.id}.jar")
        if (ownJar.exists()) return ownJar
        val parentId = detail.inheritsFrom
        if (parentId != null) {
            val parentJar = File(paths.versionDir(parentId), "$parentId.jar")
            if (parentJar.exists()) return parentJar
        }
        return ownJar
    }
}
