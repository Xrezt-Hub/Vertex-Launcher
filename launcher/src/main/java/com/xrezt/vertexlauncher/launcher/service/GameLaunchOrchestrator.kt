package com.xrezt.vertexlauncher.launcher.service

import android.content.Context
import com.xrezt.vertexlauncher.auth.repository.AuthRepository
import com.xrezt.vertexlauncher.core.db.InstanceDao
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.GameInstance
import com.xrezt.vertexlauncher.core.model.ServerEntry
import com.xrezt.vertexlauncher.core.storage.SettingsRepository
import com.xrezt.vertexlauncher.downloader.mojang.JavaRuntimeManager
import com.xrezt.vertexlauncher.downloader.mojang.MojangVersionInstaller
import com.xrezt.vertexlauncher.launcher.command.BuiltLaunchCommand
import com.xrezt.vertexlauncher.launcher.command.LaunchCommandBuilder
import com.xrezt.vertexlauncher.launcher.nativebridge.VertexNativeBridge
import com.xrezt.vertexlauncher.launcher.renderer.RendererConfigurator
import com.xrezt.vertexlauncher.launcher.runtime.JavaVersionSelector
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class PreparedLaunchPayload(
    val instance: GameInstance,
    val libJliPath: String,
    val command: BuiltLaunchCommand,
    val isDemoMode: Boolean
)

@Singleton
class GameLaunchOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val instanceDao: InstanceDao,
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository,
    private val versionInstaller: MojangVersionInstaller,
    private val runtimeManager: JavaRuntimeManager,
    private val javaVersionSelector: JavaVersionSelector,
    private val rendererConfigurator: RendererConfigurator,
    private val commandBuilder: LaunchCommandBuilder,
    private val logBus: LogBus
) {
    suspend fun prepareLaunch(
        instanceId: String,
        surfaceWidth: Int,
        surfaceHeight: Int,
        quickJoinServer: ServerEntry? = null
    ): PreparedLaunchPayload = withContext(Dispatchers.IO) {
        val instance = instanceDao.getById(instanceId)?.toDomain()
            ?: throw IOException("Instance '$instanceId' not found.")

        if (!instance.isInstalled) {
            throw IOException("Instance '${instance.name}' is not installed yet. Install it before launching.")
        }

        val settings = settingsRepository.getSettings()
        val session = authRepository.prepareLaunchSession(
            requireOnlineMultiplayer = quickJoinServer != null,
            allowOfflineForOwners = settings.offlinePlayForOwners
        )

        val versionDetail = versionInstaller.resolveMergedVersionDetail(instance.resolvedVersionId)
        val requiredJava = javaVersionSelector.selectRuntime(instance, versionDetail)
        val javaHome = runtimeManager.ensureRuntimeInstalled(requiredJava)
        val libJli = runtimeManager.findLibJli(javaHome)
            ?: throw IOException("libjli.so not found inside ${javaHome.absolutePath}")

        val appNativeDir = File(context.applicationInfo.nativeLibraryDir)
        val rendererBackend = instance.rendererOverride ?: settings.defaultRenderer
        val rendererEnv = rendererConfigurator.configure(rendererBackend, appNativeDir)

        val scale = settings.resolutionScalePercent.coerceIn(50, 100) / 100f
        val scaledWidth = (surfaceWidth * scale).toInt().coerceAtLeast(640)
        val scaledHeight = (surfaceHeight * scale).toInt().coerceAtLeast(360)

        val command = commandBuilder.build(
            instance = instance,
            versionDetail = versionDetail,
            session = session,
            javaHome = javaHome,
            appNativeLibDir = appNativeDir,
            rendererEnv = rendererEnv,
            settings = settings,
            surfaceWidth = scaledWidth,
            surfaceHeight = scaledHeight,
            quickJoinServer = quickJoinServer
        )

        instanceDao.updateLastPlayed(instance.id, System.currentTimeMillis())
        logBus.info(
            "Launcher",
            "Prepared ${instance.name} (${versionDetail.id}) | ${requiredJava.displayName} | ${rendererEnv.activeBackend.displayName} | ${scaledWidth}x$scaledHeight"
        )

        PreparedLaunchPayload(
            instance = instance,
            libJliPath = libJli.absolutePath,
            command = command,
            isDemoMode = session.isDemoMode
        )
    }

    /**
     * Blocking JVM entry point intended to run on a dedicated worker thread inside the `:game` process.
     */
    fun executeBlocking(payload: PreparedLaunchPayload): Int {
        val logListener: (String) -> Unit = { line ->
            logBus.info("MC", line)
        }
        VertexNativeBridge.addLogListener(logListener)
        return try {
            VertexNativeBridge.setEnvironment(payload.command.envVars)
            val exitCode = VertexNativeBridge.launchJvm(
                libJliPath = payload.libJliPath,
                workingDir = payload.command.workingDir.absolutePath,
                rendererLibName = payload.command.rendererLibName,
                args = payload.command.jvmArgs
            )
            logBus.recordExitCode(exitCode)
            exitCode
        } finally {
            VertexNativeBridge.removeLogListener(logListener)
        }
    }
}
