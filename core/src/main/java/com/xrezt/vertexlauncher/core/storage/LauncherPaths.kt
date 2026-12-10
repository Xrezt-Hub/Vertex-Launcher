package com.xrezt.vertexlauncher.core.storage

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LauncherPaths @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val baseDir: File
        get() = (context.getExternalFilesDir(null) ?: context.filesDir).also { it.mkdirs() }

    val internalRootDir: File
        get() = context.filesDir.also { it.mkdirs() }

    val runtimesDir: File
        get() = File(internalRootDir, "runtimes").also { it.mkdirs() }

    val nativeCacheDir: File
        get() = File(internalRootDir, "natives").also { it.mkdirs() }

    val versionsDir: File
        get() = File(baseDir, "versions").also { it.mkdirs() }

    val librariesDir: File
        get() = File(baseDir, "libraries").also { it.mkdirs() }

    val assetsDir: File
        get() = File(baseDir, "assets").also { it.mkdirs() }

    val instancesDir: File
        get() = File(baseDir, "instances").also { it.mkdirs() }

    val controlsDir: File
        get() = File(baseDir, "controls").also { it.mkdirs() }

    val logsDir: File
        get() = File(baseDir, "logs").also { it.mkdirs() }

    val tempDir: File
        get() = File(context.cacheDir, "vertex_tmp").also { it.mkdirs() }

    fun instanceDir(instanceId: String): File =
        File(instancesDir, instanceId).also {
            it.mkdirs()
            File(it, "mods").mkdirs()
            File(it, "resourcepacks").mkdirs()
            File(it, "shaderpacks").mkdirs()
            File(it, "saves").mkdirs()
            File(it, "config").mkdirs()
        }

    fun versionDir(versionId: String): File =
        File(versionsDir, versionId).also { it.mkdirs() }

    fun runtimeDir(folderName: String): File =
        File(runtimesDir, folderName).also { it.mkdirs() }

    fun latestLogFile(): File = File(logsDir, "latest.log")
}
