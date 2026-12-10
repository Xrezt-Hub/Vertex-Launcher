package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ContentSource(val displayName: String) {
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge")
}

@Serializable
enum class ContentKind(val folderName: String, val displayName: String) {
    MOD("mods", "Mods"),
    RESOURCE_PACK("resourcepacks", "Resource Packs"),
    SHADER_PACK("shaderpacks", "Shader Packs")
}

@Serializable
data class RemoteContentItem(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
    val source: ContentSource,
    val kind: ContentKind,
    val supportedLoaders: List<String> = emptyList(),
    val supportedVersions: List<String> = emptyList()
)

@Serializable
data class RemoteContentDependency(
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
    val sizeBytes: Long,
    val gameVersions: List<String>,
    val loaders: List<String>,
    val dependencies: List<RemoteContentDependency> = emptyList()
)

@Serializable
data class InstalledModFile(
    val fileName: String,
    val displayName: String,
    val filePath: String,
    val sizeBytes: Long,
    val enabled: Boolean,
    val kind: ContentKind,
    val sourceProjectId: String? = null,
    val sourceVersionId: String? = null,
    val source: ContentSource? = null
)
