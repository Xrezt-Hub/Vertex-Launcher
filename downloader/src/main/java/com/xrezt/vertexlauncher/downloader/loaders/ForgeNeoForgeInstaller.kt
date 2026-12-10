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
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ForgePromotionsResponse(
    val promos: Map<String, String> = emptyMap()
)

@Serializable
private data class NeoForgeVersionsResponse(
    val versions: List<String> = emptyList()
)

@Singleton
class ForgeNeoForgeInstaller @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
    private val paths: LauncherPaths,
    private val downloader: ParallelFileDownloader,
    private val logBus: LogBus
) {
    companion object {
        private const val FORGE_PROMOS_URL = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"
        private const val FORGE_MAVEN = "https://maven.minecraftforge.net/"
        private const val NEOFORGE_API_URL = "https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge"
        private const val NEOFORGE_MAVEN = "https://maven.neoforged.net/releases/"
        private const val MOJANG_MAVEN = "https://libraries.minecraft.net/"
    }

    suspend fun listLoaderVersions(
        loaderType: ModLoaderType,
        minecraftVersion: String
    ): List<LoaderVersionOption> = withContext(Dispatchers.IO) {
        when (loaderType) {
            ModLoaderType.FORGE -> {
                val request = Request.Builder().url(FORGE_PROMOS_URL).get().build()
                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IOException("Forge promos query failed (HTTP ${resp.code})")
                    val parsed = json.decodeFromString<ForgePromotionsResponse>(body)
                    val results = mutableListOf<LoaderVersionOption>()
                    parsed.promos["$minecraftVersion-recommended"]?.let {
                        results += LoaderVersionOption(ModLoaderType.FORGE, it, stable = true)
                    }
                    parsed.promos["$minecraftVersion-latest"]?.let { latest ->
                        if (results.none { it.version == latest }) {
                            results += LoaderVersionOption(ModLoaderType.FORGE, latest, stable = false)
                        }
                    }
                    results
                }
            }
            ModLoaderType.NEOFORGE -> {
                val parts = minecraftVersion.split(".")
                val prefix = if (parts.size >= 2 && parts[0] == "1") {
                    val minor = parts[1]
                    val patch = parts.getOrNull(2) ?: "0"
                    "$minor.$patch."
                } else {
                    minecraftVersion
                }
                val request = Request.Builder().url(NEOFORGE_API_URL).get().build()
                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IOException("NeoForge version query failed (HTTP ${resp.code})")
                    val parsed = json.decodeFromString<NeoForgeVersionsResponse>(body)
                    parsed.versions
                        .filter { it.startsWith(prefix) }
                        .reversed()
                        .take(20)
                        .map { v ->
                            LoaderVersionOption(
                                loaderType = ModLoaderType.NEOFORGE,
                                version = v,
                                stable = !v.contains("beta", ignoreCase = true)
                            )
                        }
                }
            }
            else -> emptyList()
        }
    }

    suspend fun install(
        loaderType: ModLoaderType,
        minecraftVersion: String,
        requestedVersion: String?,
        onStage: (String, Float) -> Unit
    ): String = withContext(Dispatchers.IO) {
        onStage("Resolving ${loaderType.displayName} build...", 0.1f)
        val loaderVersion = requestedVersion?.takeIf { it.isNotBlank() }
            ?: listLoaderVersions(loaderType, minecraftVersion).firstOrNull()?.version
            ?: throw IOException("No ${loaderType.displayName} release available for Minecraft $minecraftVersion.")

        val installerUrl = when (loaderType) {
            ModLoaderType.FORGE -> {
                val full = "$minecraftVersion-$loaderVersion"
                "${FORGE_MAVEN}net/minecraftforge/forge/$full/forge-$full-installer.jar"
            }
            ModLoaderType.NEOFORGE -> {
                "${NEOFORGE_MAVEN}net/neoforged/neoforge/$loaderVersion/neoforge-$loaderVersion-installer.jar"
            }
            else -> error("Unsupported loader: $loaderType")
        }

        val installerJar = File(paths.tempDir, "${loaderType.id}-$minecraftVersion-$loaderVersion-installer.jar")
        onStage("Downloading ${loaderType.displayName} installer JAR...", 0.25f)
        downloader.downloadSingle(
            DownloadTask(
                url = installerUrl,
                destination = installerJar,
                label = installerJar.name
            )
        )

        onStage("Unpacking ${loaderType.displayName} profile...", 0.45f)
        val versionJsonContent: String
        val installProfileContent: String?
        ZipFile(installerJar).use { zip ->
            val versionEntry = zip.getEntry("version.json")
                ?: throw IOException("Installer JAR did not contain version.json")
            versionJsonContent = zip.getInputStream(versionEntry).bufferedReader().use { it.readText() }
            installProfileContent = zip.getEntry("install_profile.json")?.let { entry ->
                zip.getInputStream(entry).bufferedReader().use { it.readText() }
            }

            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.startsWith("maven/")) {
                    val relPath = entry.name.removePrefix("maven/")
                    val dest = File(paths.librariesDir, relPath)
                    dest.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }

        val detail = json.decodeFromString<MojangVersionDetail>(versionJsonContent)
        val versionDir = paths.versionDir(detail.id)
        File(versionDir, "${detail.id}.json").writeText(versionJsonContent)
        installProfileContent?.let {
            File(versionDir, "install_profile.json").writeText(it)
        }
        installerJar.copyTo(File(versionDir, "installer.jar"), overwrite = true)

        val fallbackRepo = if (loaderType == ModLoaderType.NEOFORGE) NEOFORGE_MAVEN else FORGE_MAVEN
        val tasks = detail.libraries.mapNotNull { lib ->
            val relPath = lib.downloads?.artifact?.path ?: MavenCoordinateResolver.toRelativePath(lib.name)
            val dest = File(paths.librariesDir, relPath)
            if (dest.exists() && dest.length() > 0L) return@mapNotNull null

            val explicitUrl = lib.downloads?.artifact?.url?.takeIf { it.isNotBlank() }
            val resolvedUrl = explicitUrl ?: ((lib.url ?: fallbackRepo).trimEnd('/') + "/" + relPath)
            DownloadTask(
                url = resolvedUrl,
                destination = dest,
                expectedSha1 = lib.downloads?.artifact?.sha1?.takeIf { it.isNotBlank() },
                expectedSize = lib.downloads?.artifact?.size ?: -1L,
                label = relPath.substringAfterLast('/')
            )
        }

        onStage("Downloading ${tasks.size} ${loaderType.displayName} libraries...", 0.55f)
        downloader.downloadBatch(tasks, concurrency = 6) { progress ->
            onStage(
                "${loaderType.displayName} libs (${progress.completedFiles}/${progress.totalFiles})",
                0.55f + progress.fraction * 0.45f
            )
        }

        installerJar.delete()
        logBus.info("ModLoader", "Installed ${loaderType.displayName} profile ${detail.id} (base $MOJANG_MAVEN / $fallbackRepo)")
        detail.id
    }
}
