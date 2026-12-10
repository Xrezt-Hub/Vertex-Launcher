package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ContentSource(val displayName: String) {
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge")
}

@Serializable
enum class ContentType(val displayName: String, val folderName: String, val modrinthType: String, val curseForgeClassId: Int) {
    MOD("Mods", "mods", "mod", 6),
    RESOURCE_PACK("Resource Packs", "resourcepacks", "resourcepack", 12),
    SHADER_PACK("Shader Packs", "shaderpacks", "shader", 6552)
}

@Serializable
data class RemoteContentProject(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
    val source: ContentSource,
    val contentType: ContentType,
    val supportedVersions: List<String> = emptyList(),
    val supportedLoaders: List<String> = emptyList()
)

@Serializable
data class ContentDependency(
    val projectId: String,
    val versionId: String? = null,
    val required: Boolean = true
)

@Serializable
data class RemoteContentVersion(
    val id: String,
    val projectId: String,
    val versionNumber: String,
    val fileName: String,
    val downloadUrl: String,
    val sha1: String?,
    val fileSizeBytes: Long,
    val gameVersions: List<String>,
    val loaders: List<String>,
    val dependencies: List<ContentDependency> = emptyList()
)

@Serializable
data class InstalledModFile(
    val fileName: String,
    val filePath: String,
    val contentType: ContentType,
    val enabled: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val trackedProjectId: String? = null,
    val trackedVersionId: String? = null,
    val trackedSource: ContentSource? = null
)
