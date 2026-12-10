package com.xrezt.vertexlauncher.core.storage

import android.content.Context
import com.xrezt.vertexlauncher.core.model.JavaMajorVersion
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LauncherPaths @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val rootDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "vertex").apply { mkdirs() }

    val internalRuntimeRoot: File
        get() = File(context.filesDir, "runtimes").apply { mkdirs() }

    val sharedGameDataDir: File
        get() = File(rootDir, "shared").apply { mkdirs() }

    val versionsDir: File
        get() = File(sharedGameDataDir, "versions").apply { mkdirs() }

    val librariesDir: File
        get() = File(sharedGameDataDir, "libraries").apply { mkdirs() }

    val assetsDir: File
        get() = File(sharedGameDataDir, "assets").apply { mkdirs() }

    val assetsIndexesDir: File
        get() = File(assetsDir, "indexes").apply { mkdirs() }

    val assetsObjectsDir: File
        get() = File(assetsDir, "objects").apply { mkdirs() }

    val instancesRootDir: File
        get() = File(rootDir, "instances").apply { mkdirs() }

    val controlLayoutsDir: File
        get() = File(rootDir, "controls").apply { mkdirs() }

    val logsDir: File
        get() = File(rootDir, "logs").apply { mkdirs() }

    val cacheDir: File
        get() = File(context.cacheDir, "vertex_cache").apply { mkdirs() }

    val nativeLibDir: String
        get() = context.applicationInfo.nativeLibraryDir

    fun runtimeDir(version: JavaMajorVersion): File =
        File(internalRuntimeRoot, version.folderName).apply { mkdirs() }

    fun versionDir(versionId: String): File =
        File(versionsDir, versionId).apply { mkdirs() }

    fun versionJsonFile(versionId: String): File =
        File(versionDir(versionId), "$versionId.json")

    fun versionJarFile(versionId: String): File =
        File(versionDir(versionId), "$versionId.jar")

    fun instanceDir(instanceId: String): File =
        File(instancesRootDir, instanceId).apply { mkdirs() }

    fun instanceModsDir(instanceId: String): File =
        File(instanceDir(instanceId), "mods").apply { mkdirs() }

    fun instanceResourcePacksDir(instanceId: String): File =
        File(instanceDir(instanceId), "resourcepacks").apply { mkdirs() }

    fun instanceShaderPacksDir(instanceId: String): File =
        File(instanceDir(instanceId), "shaderpacks").apply { mkdirs() }

    fun latestLogFile(): File = File(logsDir, "latest.log")
}
