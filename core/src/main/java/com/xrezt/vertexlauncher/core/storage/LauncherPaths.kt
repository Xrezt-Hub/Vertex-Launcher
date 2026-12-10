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
    val rootDir: File
        get() = File(context.filesDir, "vertex").apply { mkdirs() }

    val runtimesDir: File
        get() = File(rootDir, "runtimes").apply { mkdirs() }

    val assetsDir: File
        get() = File(rootDir, "assets").apply { mkdirs() }

    val librariesDir: File
        get() = File(rootDir, "libraries").apply { mkdirs() }

    val versionsDir: File
        get() = File(rootDir, "versions").apply { mkdirs() }

    val instancesDir: File
        get() = File(rootDir, "instances").apply { mkdirs() }

    val controlsDir: File
        get() = File(rootDir, "controls").apply { mkdirs() }

    val logsDir: File
        get() = File(rootDir, "logs").apply { mkdirs() }

    val nativeLibsDir: File
        get() = File(context.applicationInfo.nativeLibraryDir)

    val cacheDir: File
        get() = File(context.cacheDir, "vertex_cache").apply { mkdirs() }

    fun instanceDir(instanceId: String): File =
        File(instancesDir, instanceId).apply { mkdirs() }

    fun versionDir(versionId: String): File =
        File(versionsDir, versionId).apply { mkdirs() }

    fun runtimeDir(dirName: String): File =
        File(runtimesDir, dirName).apply { mkdirs() }

    fun latestLogFile(): File = File(logsDir, "latest.log")
}
