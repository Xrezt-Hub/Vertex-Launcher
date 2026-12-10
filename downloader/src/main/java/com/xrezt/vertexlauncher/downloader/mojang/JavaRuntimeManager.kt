package com.xrezt.vertexlauncher.downloader.mojang

import android.os.Build
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.CpuAbi
import com.xrezt.vertexlauncher.core.model.JavaMajorVersion
import com.xrezt.vertexlauncher.core.model.JavaRuntimeSpec
import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import com.xrezt.vertexlauncher.downloader.engine.DownloadTask
import com.xrezt.vertexlauncher.downloader.engine.ParallelFileDownloader
import com.xrezt.vertexlauncher.downloader.engine.RuntimeArchiveExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JavaRuntimeManager @Inject constructor(
    private val paths: LauncherPaths,
    private val downloader: ParallelFileDownloader,
    private val extractor: RuntimeArchiveExtractor,
    private val logBus: LogBus
) {
    val deviceAbi: CpuAbi by lazy { CpuAbi.detect(Build.SUPPORTED_ABIS) }

    fun getRuntimeCatalog(abi: CpuAbi = deviceAbi): List<JavaRuntimeSpec> {
        val archToken = when (abi) {
            CpuAbi.ARM64_V8A -> "arm64"
            CpuAbi.ARMEABI_V7A -> "arm"
            CpuAbi.X86_64 -> "x86_64"
        }

        val specs = listOf(
            JavaRuntimeSpec(
                version = JavaMajorVersion.JAVA_8,
                abi = abi,
                downloadUrl = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre8-pojav/jre8-$archToken-20230928-release.tar.xz",
                sha1 = ""
            ),
            JavaRuntimeSpec(
                version = JavaMajorVersion.JAVA_17,
                abi = abi,
                downloadUrl = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre17-pojav/jre17-$archToken-20230928-release.tar.xz",
                sha1 = ""
            ),
            JavaRuntimeSpec(
                version = JavaMajorVersion.JAVA_21,
                abi = abi,
                downloadUrl = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre21-pojav/jre21-$archToken-20240710-release.tar.xz",
                sha1 = ""
            )
        )

        return specs.map { spec ->
            val dir = resolveJavaHome(spec.version)
            spec.copy(
                installedPath = dir?.absolutePath,
                isInstalled = dir != null && findLibJli(dir) != null
            )
        }
    }

    fun resolveJavaHome(version: JavaMajorVersion): File? {
        val base = paths.runtimeDir(version.folderName)
        if (!base.exists()) return null
        if (findLibJli(base) != null) return base
        return base.listFiles()?.firstOrNull { it.isDirectory && findLibJli(it) != null }
    }

    fun findLibJli(javaHome: File): File? {
        val candidates = listOf(
            File(javaHome, "lib/jli/libjli.so"),
            File(javaHome, "lib/libjli.so"),
            File(javaHome, "lib/aarch64/jli/libjli.so"),
            File(javaHome, "lib/arm/jli/libjli.so"),
            File(javaHome, "lib/amd64/jli/libjli.so"),
            File(javaHome, "jre/lib/aarch64/jli/libjli.so"),
            File(javaHome, "jre/lib/arm/jli/libjli.so")
        )
        candidates.firstOrNull { it.exists() && it.isFile }?.let { return it }
        return javaHome.walkTopDown().maxDepth(5).firstOrNull { it.isFile && it.name == "libjli.so" }
    }

    fun findLibJvmDir(javaHome: File): File? {
        return javaHome.walkTopDown()
            .maxDepth(6)
            .firstOrNull { it.isFile && it.name == "libjvm.so" }
            ?.parentFile
    }

    suspend fun ensureRuntimeInstalled(
        version: JavaMajorVersion,
        onStatus: (String, Float) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        resolveJavaHome(version)?.let { existing ->
            if (findLibJli(existing) != null) {
                logBus.info("Runtime", "Using installed ${version.displayName} at ${existing.absolutePath}")
                return@withContext existing
            }
        }

        val spec = getRuntimeCatalog().firstOrNull { it.version == version }
            ?: throw IOException("No Java runtime package found for ${version.displayName} (${deviceAbi.abiName})")

        val archiveFile = File(paths.tempDir, "${version.folderName}-${deviceAbi.abiName}.tar.xz")
        val targetDir = paths.runtimeDir(version.folderName)

        onStatus("Downloading ${version.displayName} (${deviceAbi.abiName})...", 0.1f)
        logBus.info("Runtime", "Downloading ${spec.downloadUrl}")

        downloader.downloadSingle(
            task = DownloadTask(
                url = spec.downloadUrl,
                destination = archiveFile,
                expectedSha1 = spec.sha1.takeIf { it.isNotBlank() },
                label = "${version.folderName}.tar.xz"
            )
        )

        onStatus("Extracting ${version.displayName}...", 0.7f)
        targetDir.deleteRecursively()
        targetDir.mkdirs()

        extractor.extractArchive(archiveFile, targetDir)
        archiveFile.delete()

        val resolved = resolveJavaHome(version)
            ?: throw IOException("Extracted ${version.displayName}, but libjli.so was not found inside ${targetDir.absolutePath}")

        File(targetDir, ".vertex_runtime_ready").writeText(spec.abi.abiName)
        onStatus("${version.displayName} ready", 1.0f)
        logBus.info("Runtime", "Installed ${version.displayName} at ${resolved.absolutePath}")
        resolved
    }

    suspend fun deleteRuntime(version: JavaMajorVersion) = withContext(Dispatchers.IO) {
        paths.runtimeDir(version.folderName).deleteRecursively()
        logBus.info("Runtime", "Removed ${version.displayName}")
    }
}
