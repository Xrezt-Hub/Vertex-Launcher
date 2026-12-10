package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ContentSource(val displayName: String) {
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge")
}

@Serializable
enum class ContentType(val displayName: String, val folderName: String, val modrinthFacet: String, val curseForgeClassId: Int) {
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
    val loaders: List<String> = emptyList()
)

@Serializable
data class ContentDependency(
    val projectId: String,
    val versionId: String?,
    val required: Boolean
)

@Serializable
data class RemoteContentVersion(
    val id: String,
    val projectId: String,
    val name: String,
    val versionNumber: String,
    val gameVersions: List<String>,
    val loaders: List<String>,
    val downloadUrl: String,
    val fileName: String,
    val sha1: String?,
    val fileSizeBytes: Long,
    val dependencies: List<ContentDependency> = emptyList()
)

@Serializable
data class InstalledModItem(
    val fileName: String,
    val filePath: String,
    val displayName: String,
    val enabled: Boolean,
    val sizeBytes: Long,
    val contentType: ContentType,
    val projectId: String? = null,
    val installedVersionId: String? = null,
    val source: ContentSource? = null
)
