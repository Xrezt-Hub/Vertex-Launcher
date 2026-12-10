package com.xrezt.vertexlauncher.downloader.content

import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.ContentSource
import com.xrezt.vertexlauncher.core.model.ContentType
import com.xrezt.vertexlauncher.core.model.GameInstance
import com.xrezt.vertexlauncher.core.model.InstalledModFile
import com.xrezt.vertexlauncher.core.model.RemoteContentProject
import com.xrezt.vertexlauncher.core.model.RemoteContentVersion
import com.xrezt.vertexlauncher.downloader.engine.DownloadTask
import com.xrezt.vertexlauncher.downloader.engine.ParallelFileDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class TrackedContentRecord(
    val fileName: String,
    val contentType: ContentType,
    val projectId: String,
    val versionId: String,
    val source: ContentSource
)

@Singleton
class ModManagerRepository @Inject constructor(
    private val modrinthClient: ModrinthClient,
    private val curseForgeClient: CurseForgeClient,
    private val downloader: ParallelFileDownloader,
    private val json: Json,
    private val logBus: LogBus
) {
    private val trackingFileName = ".vertex-content-index.json"

    suspend fun searchProjects(
        query: String,
        source: ContentSource,
        contentType: ContentType,
        instance: GameInstance?
    ): List<RemoteContentProject> = when (source) {
        ContentSource.MODRINTH -> modrinthClient.search(
            query = query,
            contentType = contentType,
            minecraftVersion = instance?.minecraftVersion,
            modLoader = instance?.modLoader
        )
        ContentSource.CURSEFORGE -> curseForgeClient.search(
            query = query,
            contentType = contentType,
            minecraftVersion = instance?.minecraftVersion,
            modLoader = instance?.modLoader
        )
    }

    suspend fun installProjectWithDependencies(
        project: RemoteContentProject,
        instance: GameInstance,
        onStatus: (String) -> Unit = {}
    ): List<InstalledModFile> = withContext(Dispatchers.IO) {
        val visited = mutableSetOf<String>()
        val installed = mutableListOf<InstalledModFile>()
        installRecursive(
            projectId = project.id,
            explicitVersionId = null,
            source = project.source,
            contentType = project.contentType,
            instance = instance,
            visited = visited,
            installedOut = installed,
            onStatus = onStatus
        )
        installed
    }

    private suspend fun installRecursive(
        projectId: String,
        explicitVersionId: String?,
        source: ContentSource,
        contentType: ContentType,
        instance: GameInstance,
        visited: MutableSet<String>,
        installedOut: MutableList<InstalledModFile>,
        onStatus: (String) -> Unit
    ) {
        if (!visited.add("$source:$projectId")) return

        val chosenVersion: RemoteContentVersion = when (source) {
            ContentSource.MODRINTH -> {
                if (explicitVersionId != null) {
                    modrinthClient.getVersionById(explicitVersionId)
                } else {
                    modrinthClient.getCompatibleVersions(
                        projectId = projectId,
                        minecraftVersion = instance.minecraftVersion,
                        modLoader = instance.modLoader,
                        contentType = contentType
                    ).firstOrNull()
                }
            }
            ContentSource.CURSEFORGE -> {
                curseForgeClient.getCompatibleVersions(
                    modId = projectId,
                    minecraftVersion = instance.minecraftVersion,
                    modLoader = instance.modLoader,
                    contentType = contentType
                ).firstOrNull()
            }
        } ?: throw IOException(
            "No compatible build found for $projectId on ${instance.minecraftVersion} (${instance.modLoader.displayName})."
        )

        val folder = File(instance.gameDirPath, contentType.folderName).also { it.mkdirs() }
        val destination = File(folder, chosenVersion.fileName)

        onStatus("Downloading ${chosenVersion.fileName}...")
        downloader.downloadSingle(
            DownloadTask(
                url = chosenVersion.downloadUrl,
                destination = destination,
                expectedSha1 = chosenVersion.sha1,
                expectedSize = chosenVersion.fileSizeBytes,
                label = chosenVersion.fileName
            )
        )

        recordTracking(
            instance = instance,
            record = TrackedContentRecord(
                fileName = destination.name,
                contentType = contentType,
                projectId = projectId,
                versionId = chosenVersion.id,
                source = source
            )
        )

        installedOut += InstalledModFile(
            fileName = destination.name,
            filePath = destination.absolutePath,
            contentType = contentType,
            enabled = true,
            sizeBytes = destination.length(),
            lastModified = destination.lastModified(),
            trackedProjectId = projectId,
            trackedVersionId = chosenVersion.id,
            trackedSource = source
        )
        logBus.info("ModManager", "Installed ${chosenVersion.fileName} into ${instance.name}/${contentType.folderName}")

        for (dep in chosenVersion.dependencies.filter { it.required }) {
            runCatching {
                installRecursive(
                    projectId = dep.projectId,
                    explicitVersionId = dep.versionId,
                    source = source,
                    contentType = contentType,
                    instance = instance,
                    visited = visited,
                    installedOut = installedOut,
                    onStatus = onStatus
                )
            }.onFailure { ex ->
                logBus.warn("ModManager", "Dependency ${dep.projectId} skipped: ${ex.message}")
            }
        }
    }

    suspend fun listInstalled(instance: GameInstance, contentType: ContentType): List<InstalledModFile> =
        withContext(Dispatchers.IO) {
            val folder = File(instance.gameDirPath, contentType.folderName)
            if (!folder.exists()) return@withContext emptyList()
            val tracked = loadTracking(instance)
                .filter { it.contentType == contentType }
                .associateBy { it.fileName }

            folder.listFiles()
                .orEmpty()
                .filter { it.isFile && !it.name.startsWith(".") }
                .sortedBy { it.name.lowercase() }
                .map { file ->
                    val enabled = !file.name.endsWith(".disabled")
                    val canonicalName = file.name.removeSuffix(".disabled")
                    val meta = tracked[canonicalName] ?: tracked[file.name]
                    InstalledModFile(
                        fileName = file.name,
                        filePath = file.absolutePath,
                        contentType = contentType,
                        enabled = enabled,
                        sizeBytes = file.length(),
                        lastModified = file.lastModified(),
                        trackedProjectId = meta?.projectId,
                        trackedVersionId = meta?.versionId,
                        trackedSource = meta?.source
                    )
                }
        }

    suspend fun toggleEnabled(modFile: InstalledModFile): Boolean = withContext(Dispatchers.IO) {
        val current = File(modFile.filePath)
        if (!current.exists()) return@withContext false
        val target = if (modFile.enabled) {
            File(current.parentFile, "${current.name}.disabled")
        } else {
            File(current.parentFile, current.name.removeSuffix(".disabled"))
        }
        current.renameTo(target)
    }

    suspend fun deleteInstalled(instance: GameInstance, modFile: InstalledModFile): Boolean =
        withContext(Dispatchers.IO) {
            val deleted = File(modFile.filePath).delete()
            if (deleted) {
                val canonical = modFile.fileName.removeSuffix(".disabled")
                val remaining = loadTracking(instance).filterNot { it.fileName == canonical || it.fileName == modFile.fileName }
                saveTracking(instance, remaining)
            }
            deleted
        }

    suspend fun updateInstalled(instance: GameInstance, modFile: InstalledModFile): Boolean =
        withContext(Dispatchers.IO) {
            val projectId = modFile.trackedProjectId ?: return@withContext false
            val source = modFile.trackedSource ?: return@withContext false
            val latest = when (source) {
                ContentSource.MODRINTH -> modrinthClient.getCompatibleVersions(
                    projectId,
                    instance.minecraftVersion,
                    instance.modLoader,
                    modFile.contentType
                ).firstOrNull()
                ContentSource.CURSEFORGE -> curseForgeClient.getCompatibleVersions(
                    projectId,
                    instance.minecraftVersion,
                    instance.modLoader,
                    modFile.contentType
                ).firstOrNull()
            } ?: return@withContext false

            if (latest.id == modFile.trackedVersionId) return@withContext false

            val folder = File(instance.gameDirPath, modFile.contentType.folderName).also { it.mkdirs() }
            val dest = File(folder, latest.fileName)
            downloader.downloadSingle(
                DownloadTask(
                    url = latest.downloadUrl,
                    destination = dest,
                    expectedSha1 = latest.sha1,
                    expectedSize = latest.fileSizeBytes,
                    label = latest.fileName
                )
            )
            val oldFile = File(modFile.filePath)
            if (oldFile.absolutePath != dest.absolutePath) {
                oldFile.delete()
            }
            recordTracking(
                instance,
                TrackedContentRecord(
                    fileName = dest.name,
                    contentType = modFile.contentType,
                    projectId = projectId,
                    versionId = latest.id,
                    source = source
                )
            )
            logBus.info("ModManager", "Updated ${modFile.fileName} -> ${dest.name}")
            true
        }

    private fun loadTracking(instance: GameInstance): List<TrackedContentRecord> {
        val file = File(instance.gameDirPath, trackingFileName)
        if (!file.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<TrackedContentRecord>>(file.readText()) }
            .getOrDefault(emptyList())
    }

    private fun saveTracking(instance: GameInstance, records: List<TrackedContentRecord>) {
        val file = File(instance.gameDirPath, trackingFileName)
        runCatching { file.writeText(json.encodeToString(records)) }
    }

    private fun recordTracking(instance: GameInstance, record: TrackedContentRecord) {
        val updated = loadTracking(instance)
            .filterNot { it.projectId == record.projectId && it.contentType == record.contentType } + record
        saveTracking(instance, updated)
    }
}
