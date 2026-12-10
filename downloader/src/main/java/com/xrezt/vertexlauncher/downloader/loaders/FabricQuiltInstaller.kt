package com.xrezt.vertexlauncher.downloader.loaders

import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.ModLoaderType
import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import com.xrezt.vertexlauncher.downloader.engine.DownloadTask
import com.xrezt.vertexlauncher.downloader.engine.ParallelFileDownloader
import com.xrezt.vertexlauncher.downloader.model.MavenCoordinateResolver
import com.xrezt.vertexlauncher.downloader.model.MojangVersionDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class FabricLoaderEntry(
    val loader: FabricLoaderMeta
)

@Serializable
private data class FabricLoaderMeta(
    val version: String,
    val stable: Boolean = true
)

@Singleton
class FabricQuiltInstaller @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
    private val paths: LauncherPaths,
    private val downloader: ParallelFileDownloader,
    private val logBus: LogBus
) {
    private fun metaBaseUrl(loaderType: ModLoaderType): String = when (loaderType) {
        ModLoaderType.FABRIC -> "https://meta.fabricmc.net/v2"
        ModLoaderType.QUILT -> "https://meta.quiltmc.org/v3"
        else -> error("Unsupported loader type for FabricQuiltInstaller: $loaderType")
    }

    private fun defaultMavenUrl(loaderType: ModLoaderType): String = when (loaderType) {
        ModLoaderType.FABRIC -> "https://maven.fabricmc.net/"
        ModLoaderType.QUILT -> "https://maven.quiltmc.org/repository/release/"
        else -> "https://libraries.minecraft.net/"
    }

    suspend fun listLoaderVersions(
        loaderType: ModLoaderType,
        minecraftVersion: String
    ): List<LoaderVersionOption> = withContext(Dispatchers.IO) {
        val url = "${metaBaseUrl(loaderType)}/versions/loader/$minecraftVersion"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Failed to fetch ${loaderType.displayName} versions for $minecraftVersion (HTTP ${response.code})")
            }
            val parsed = json.decodeFromString<List<FabricLoaderEntry>>(body)
            parsed.map {
                LoaderVersionOption(
                    loaderType = loaderType,
                    version = it.loader.version,
                    stable = it.loader.stable
                )
            }
        }
    }

    suspend fun install(
        loaderType: ModLoaderType,
        minecraftVersion: String,
        requestedVersion: String?,
        onStage: (String, Float) -> Unit
    ): String = withContext(Dispatchers.IO) {
        onStage("Querying ${loaderType.displayName} loader metadata...", 0.1f)
        val loaderVersion = requestedVersion?.takeIf { it.isNotBlank() }
            ?: listLoaderVersions(loaderType, minecraftVersion).firstOrNull { it.stable }?.version
            ?: listLoaderVersions(loaderType, minecraftVersion).firstOrNull()?.version
            ?: throw IOException("${loaderType.displayName} has no compatible build for Minecraft $minecraftVersion.")

        val profileUrl = "${metaBaseUrl(loaderType)}/versions/loader/$minecraftVersion/$loaderVersion/profile/json"
        logBus.info("ModLoader", "Fetching profile JSON from $profileUrl")

        val profileJson = httpClient.newCall(Request.Builder().url(profileUrl).get().build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Failed to download ${loaderType.displayName} profile (HTTP ${resp.code})")
            }
            body
        }

        val detail = json.decodeFromString<MojangVersionDetail>(profileJson)
        val versionDir = paths.versionDir(detail.id)
        File(versionDir, "${detail.id}.json").writeText(profileJson)

        val fallbackRepo = defaultMavenUrl(loaderType)
        val tasks = detail.libraries.map { lib ->
            val relPath = MavenCoordinateResolver.toRelativePath(lib.name)
            val repoBase = (lib.url ?: fallbackRepo).trimEnd('/') + "/"
            DownloadTask(
                url = repoBase + relPath,
                destination = File(paths.librariesDir, relPath),
                label = relPath.substringAfterLast('/')
            )
        }

        onStage("Downloading ${tasks.size} ${loaderType.displayName} libraries...", 0.35f)
        downloader.downloadBatch(tasks, concurrency = 6) { progress ->
            onStage(
                "${loaderType.displayName} libs (${progress.completedFiles}/${progress.totalFiles})",
                0.35f + progress.fraction * 0.65f
            )
        }

        logBus.info("ModLoader", "Installed ${loaderType.displayName} profile: ${detail.id}")
        detail.id
    }
}
