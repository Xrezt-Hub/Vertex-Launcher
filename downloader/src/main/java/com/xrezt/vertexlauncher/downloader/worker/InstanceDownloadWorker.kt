package com.xrezt.vertexlauncher.downloader.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xrezt.vertexlauncher.core.db.InstanceDao
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.JavaMajorVersion
import com.xrezt.vertexlauncher.core.model.ModLoaderType
import com.xrezt.vertexlauncher.downloader.loaders.ModLoaderInstaller
import com.xrezt.vertexlauncher.downloader.mojang.JavaRuntimeManager
import com.xrezt.vertexlauncher.downloader.mojang.MojangVersionInstaller
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveDownloadState(
    val instanceId: String? = null,
    val title: String = "",
    val stageMessage: String = "",
    val progress: Float = 0f,
    val isActive: Boolean = false,
    val errorMessage: String? = null
)

@Singleton
class DownloadProgressBus @Inject constructor() {
    private val _state = MutableStateFlow(ActiveDownloadState())
    val state: StateFlow<ActiveDownloadState> = _state.asStateFlow()

    fun update(state: ActiveDownloadState) {
        _state.value = state
    }

    fun clear() {
        _state.value = ActiveDownloadState()
    }
}

@HiltWorker
class InstanceDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val instanceDao: InstanceDao,
    private val mojangInstaller: MojangVersionInstaller,
    private val modLoaderInstaller: ModLoaderInstaller,
    private val runtimeManager: JavaRuntimeManager,
    private val progressBus: DownloadProgressBus,
    private val logBus: LogBus
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_INSTANCE_ID = "instance_id"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"

        fun enqueue(context: Context, instanceId: String) {
            val request = OneTimeWorkRequestBuilder<InstanceDownloadWorker>()
                .setInputData(workDataOf(KEY_INSTANCE_ID to instanceId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "install_instance_$instanceId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    override suspend fun doWork(): Result {
        val instanceId = inputData.getString(KEY_INSTANCE_ID)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing instance ID"))

        val entity = instanceDao.getById(instanceId)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Instance not found: $instanceId"))
        val instance = entity.toDomain()

        return try {
            emitProgress(instance.id, instance.name, "Installing Minecraft ${instance.minecraftVersion}...", 0.02f)

            val vanillaDetail = mojangInstaller.installVanillaVersion(instance.minecraftVersion) { stage, frac ->
                val scaled = frac * 0.65f
                progressBus.update(
                    ActiveDownloadState(
                        instanceId = instance.id,
                        title = instance.name,
                        stageMessage = stage,
                        progress = scaled,
                        isActive = true
                    )
                )
            }

            val requiredJava = instance.javaVersionOverride
                ?: vanillaDetail.javaVersion?.majorVersion?.let { JavaMajorVersion.fromMajor(it) }
                ?: inferJavaForMinecraftVersion(instance.minecraftVersion)

            runtimeManager.ensureRuntimeInstalled(requiredJava) { stage, frac ->
                progressBus.update(
                    ActiveDownloadState(
                        instanceId = instance.id,
                        title = instance.name,
                        stageMessage = stage,
                        progress = 0.65f + (frac * 0.20f),
                        isActive = true
                    )
                )
            }

            val resolvedVersionId = if (instance.modLoader != ModLoaderType.VANILLA) {
                modLoaderInstaller.installLoader(
                    loaderType = instance.modLoader,
                    minecraftVersion = instance.minecraftVersion,
                    requestedLoaderVersion = instance.modLoaderVersion
                ) { stage, frac ->
                    progressBus.update(
                        ActiveDownloadState(
                            instanceId = instance.id,
                            title = instance.name,
                            stageMessage = stage,
                            progress = 0.85f + (frac * 0.14f),
                            isActive = true
                        )
                    )
                }
            } else {
                instance.minecraftVersion
            }

            instanceDao.markInstalled(
                id = instance.id,
                installed = true,
                resolvedVersionId = resolvedVersionId
            )

            emitProgress(instance.id, instance.name, "Installation complete", 1.0f, active = false)
            logBus.info("Installer", "Instance '${instance.name}' ready (resolved version: $resolvedVersionId).")
            Result.success()
        } catch (ex: Exception) {
            val msg = ex.message ?: "Installation failed"
            logBus.error("Installer", "Install failed for '${instance.name}': $msg")
            progressBus.update(
                ActiveDownloadState(
                    instanceId = instance.id,
                    title = instance.name,
                    stageMessage = "Install failed",
                    progress = 0f,
                    isActive = false,
                    errorMessage = msg
                )
            )
            Result.failure(Data.Builder().putString(KEY_ERROR, msg).build())
        }
    }

    private suspend fun emitProgress(
        instanceId: String,
        title: String,
        stage: String,
        progress: Float,
        active: Boolean = true
    ) {
        progressBus.update(
            ActiveDownloadState(
                instanceId = instanceId,
                title = title,
                stageMessage = stage,
                progress = progress,
                isActive = active
            )
        )
        setProgress(workDataOf(KEY_STAGE to stage, KEY_PROGRESS to progress))
    }

    private fun inferJavaForMinecraftVersion(mcVersion: String): JavaMajorVersion {
        val parts = mcVersion.split(".").mapNotNull { it.toIntOrNull() }
        val minor = parts.getOrNull(1) ?: 21
        val patch = parts.getOrNull(2) ?: 0
        return when {
            minor <= 16 -> JavaMajorVersion.JAVA_8
            minor < 20 || (minor == 20 && patch < 5) -> JavaMajorVersion.JAVA_17
            else -> JavaMajorVersion.JAVA_21
        }
    }
}
