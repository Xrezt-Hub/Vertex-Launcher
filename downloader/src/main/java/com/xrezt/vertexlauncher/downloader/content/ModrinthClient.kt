package com.xrezt.vertexlauncher.downloader.content

import com.xrezt.vertexlauncher.core.model.ContentDependency
import com.xrezt.vertexlauncher.core.model.ContentSource
import com.xrezt.vertexlauncher.core.model.ContentType
import com.xrezt.vertexlauncher.core.model.ModLoaderType
import com.xrezt.vertexlauncher.core.model.RemoteContentProject
import com.xrezt.vertexlauncher.core.model.RemoteContentVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ModrinthSearchResponse(
    val hits: List<ModrinthHit> = emptyList()
)

@Serializable
private data class ModrinthHit(
    @SerialName("project_id") val projectId: String,
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val author: String = "",
    @SerialName("icon_url") val iconUrl: String? = null,
    val downloads: Long = 0L,
    val versions: List<String> = emptyList(),
    val categories: List<String> = emptyList()
)

@Serializable
private data class ModrinthVersionDto(
    val id: String,
    @SerialName("project_id") val projectId: String,
    @SerialName("version_number") val versionNumber: String = "",
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val files: List<ModrinthFileDto> = emptyList(),
    val dependencies: List<ModrinthDependencyDto> = emptyList()
)

@Serializable
private data class ModrinthFileDto(
    val url: String,
    val filename: String,
    val primary: Boolean = false,
    val size: Long = 0L,
    val hashes: Map<String, String> = emptyMap()
)

@Serializable
private data class ModrinthDependencyDto(
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("dependency_type") val dependencyType: String = "optional"
)

@Singleton
class ModrinthClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val BASE_URL = "https://api.modrinth.com/v2"
    }

    suspend fun search(
        query: String,
        contentType: ContentType,
        minecraftVersion: String?,
        modLoader: ModLoaderType?,
        limit: Int = 25,
        offset: Int = 0
    ): List<RemoteContentProject> = withContext(Dispatchers.IO) {
        val facets = mutableListOf<String>()
        facets += "[\"project_type:${contentType.modrinthType}\"]"
        if (!minecraftVersion.isNullOrBlank()) {
            facets += "[\"versions:$minecraftVersion\"]"
        }
        if (contentType == ContentType.MOD && modLoader != null && modLoader != ModLoaderType.VANILLA) {
            facets += "[\"categories:${modLoader.id}\"]"
        }

        val url = "$BASE_URL/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("facets", "[${facets.joinToString(",")}]")
            .build()

        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Modrinth search failed (HTTP ${response.code})")
            }
            val parsed = json.decodeFromString<ModrinthSearchResponse>(body)
            parsed.hits.map { hit ->
                RemoteContentProject(
                    id = hit.projectId,
                    slug = hit.slug,
                    title = hit.title,
                    description = hit.description,
                    author = hit.author,
                    iconUrl = hit.iconUrl,
                    downloads = hit.downloads,
                    source = ContentSource.MODRINTH,
                    contentType = contentType,
                    supportedVersions = hit.versions,
                    supportedLoaders = hit.categories
                )
            }
        }
    }

    suspend fun getCompatibleVersions(
        projectId: String,
        minecraftVersion: String?,
        modLoader: ModLoaderType?,
        contentType: ContentType
    ): List<RemoteContentVersion> = withContext(Dispatchers.IO) {
        val urlBuilder = "$BASE_URL/project/$projectId/version".toHttpUrl().newBuilder()
        if (!minecraftVersion.isNullOrBlank()) {
            urlBuilder.addQueryParameter("game_versions", "[\"$minecraftVersion\"]")
        }
        if (contentType == ContentType.MOD && modLoader != null && modLoader != ModLoaderType.VANILLA) {
            urlBuilder.addQueryParameter("loaders", "[\"${modLoader.id}\"]")
        }

        val request = Request.Builder().url(urlBuilder.build()).get().build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Modrinth versions fetch failed (HTTP ${response.code})")
            }
            val parsed = json.decodeFromString<List<ModrinthVersionDto>>(body)
            parsed.mapNotNull { dto ->
                val primaryFile = dto.files.firstOrNull { it.primary } ?: dto.files.firstOrNull()
                    ?: return@mapNotNull null
                RemoteContentVersion(
                    id = dto.id,
                    projectId = dto.projectId,
                    versionNumber = dto.versionNumber,
                    fileName = primaryFile.filename,
                    downloadUrl = primaryFile.url,
                    sha1 = primaryFile.hashes["sha1"],
                    fileSizeBytes = primaryFile.size,
                    gameVersions = dto.gameVersions,
                    loaders = dto.loaders,
                    dependencies = dto.dependencies.mapNotNull { dep ->
                        val depProject = dep.projectId ?: return@mapNotNull null
                        ContentDependency(
                            projectId = depProject,
                            versionId = dep.versionId,
                            required = dep.dependencyType.equals("required", ignoreCase = true)
                        )
                    }
                )
            }
        }
    }

    suspend fun getVersionById(versionId: String): RemoteContentVersion? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$BASE_URL/version/$versionId").get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body?.string().orEmpty()
            val dto = json.decodeFromString<ModrinthVersionDto>(body)
            val primaryFile = dto.files.firstOrNull { it.primary } ?: dto.files.firstOrNull() ?: return@withContext null
            RemoteContentVersion(
                id = dto.id,
                projectId = dto.projectId,
                versionNumber = dto.versionNumber,
                fileName = primaryFile.filename,
                downloadUrl = primaryFile.url,
                sha1 = primaryFile.hashes["sha1"],
                fileSizeBytes = primaryFile.size,
                gameVersions = dto.gameVersions,
                loaders = dto.loaders,
                dependencies = dto.dependencies.mapNotNull { dep ->
                    val depProject = dep.projectId ?: return@mapNotNull null
                    ContentDependency(
                        projectId = depProject,
                        versionId = dep.versionId,
                        required = dep.dependencyType.equals("required", ignoreCase = true)
                    )
                }
            )
        }
    }
}
