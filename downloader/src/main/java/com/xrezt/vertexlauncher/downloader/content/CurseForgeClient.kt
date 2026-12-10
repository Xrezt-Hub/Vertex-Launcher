package com.xrezt.vertexlauncher.downloader.content

import com.xrezt.vertexlauncher.core.model.ContentDependency
import com.xrezt.vertexlauncher.core.model.ContentSource
import com.xrezt.vertexlauncher.core.model.ContentType
import com.xrezt.vertexlauncher.core.model.ModLoaderType
import com.xrezt.vertexlauncher.core.model.RemoteContentProject
import com.xrezt.vertexlauncher.core.model.RemoteContentVersion
import com.xrezt.vertexlauncher.core.storage.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class CfSearchResponse(
    val data: List<CfModDto> = emptyList()
)

@Serializable
private data class CfFilesResponse(
    val data: List<CfFileDto> = emptyList()
)

@Serializable
private data class CfModDto(
    val id: Int,
    val slug: String = "",
    val name: String = "",
    val summary: String = "",
    val downloadCount: Long = 0L,
    val authors: List<CfAuthorDto> = emptyList(),
    val logo: CfLogoDto? = null
)

@Serializable
private data class CfAuthorDto(val name: String = "")

@Serializable
private data class CfLogoDto(val thumbnailUrl: String? = null, val url: String? = null)

@Serializable
private data class CfFileDto(
    val id: Int,
    val modId: Int,
    val displayName: String = "",
    val fileName: String = "",
    val fileLength: Long = 0L,
    val downloadUrl: String? = null,
    val gameVersions: List<String> = emptyList(),
    val hashes: List<CfHashDto> = emptyList(),
    val dependencies: List<CfDependencyDto> = emptyList()
)

@Serializable
private data class CfHashDto(val value: String, val algo: Int)

@Serializable
private data class CfDependencyDto(val modId: Int, val relationType: Int)

@Singleton
class CurseForgeClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
    private val settingsRepository: SettingsRepository
) {
    companion object {
        private const val BASE_URL = "https://api.curseforge.com/v1"
        private const val MINECRAFT_GAME_ID = "432"
    }

    private suspend fun requireApiKey(): String {
        val key = settingsRepository.getSettings().curseForgeApiKey.trim()
        if (key.isBlank()) {
            throw IOException("CurseForge API key not set. Add your CurseForge API key in Settings or switch to Modrinth.")
        }
        return key
    }

    private fun mapLoaderTypeId(loader: ModLoaderType?): String? = when (loader) {
        ModLoaderType.FORGE -> "1"
        ModLoaderType.FABRIC -> "4"
        ModLoaderType.QUILT -> "5"
        ModLoaderType.NEOFORGE -> "6"
        else -> null
    }

    suspend fun search(
        query: String,
        contentType: ContentType,
        minecraftVersion: String?,
        modLoader: ModLoaderType?,
        pageSize: Int = 25
    ): List<RemoteContentProject> = withContext(Dispatchers.IO) {
        val apiKey = requireApiKey()
        val urlBuilder = "$BASE_URL/mods/search".toHttpUrl().newBuilder()
            .addQueryParameter("gameId", MINECRAFT_GAME_ID)
            .addQueryParameter("classId", contentType.curseForgeClassId.toString())
            .addQueryParameter("searchFilter", query)
            .addQueryParameter("pageSize", pageSize.toString())
            .addQueryParameter("sortField", "2")
            .addQueryParameter("sortOrder", "desc")

        if (!minecraftVersion.isNullOrBlank()) {
            urlBuilder.addQueryParameter("gameVersion", minecraftVersion)
        }
        if (contentType == ContentType.MOD) {
            mapLoaderTypeId(modLoader)?.let { urlBuilder.addQueryParameter("modLoaderType", it) }
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("x-api-key", apiKey)
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("CurseForge search failed (HTTP ${response.code})")
            }
            val parsed = json.decodeFromString<CfSearchResponse>(body)
            parsed.data.map { dto ->
                RemoteContentProject(
                    id = dto.id.toString(),
                    slug = dto.slug,
                    title = dto.name,
                    description = dto.summary,
                    author = dto.authors.firstOrNull()?.name ?: "Unknown",
                    iconUrl = dto.logo?.thumbnailUrl ?: dto.logo?.url,
                    downloads = dto.downloadCount,
                    source = ContentSource.CURSEFORGE,
                    contentType = contentType
                )
            }
        }
    }

    suspend fun getCompatibleVersions(
        modId: String,
        minecraftVersion: String?,
        modLoader: ModLoaderType?,
        contentType: ContentType
    ): List<RemoteContentVersion> = withContext(Dispatchers.IO) {
        val apiKey = requireApiKey()
        val urlBuilder = "$BASE_URL/mods/$modId/files".toHttpUrl().newBuilder()
            .addQueryParameter("pageSize", "20")

        if (!minecraftVersion.isNullOrBlank()) {
            urlBuilder.addQueryParameter("gameVersion", minecraftVersion)
        }
        if (contentType == ContentType.MOD) {
            mapLoaderTypeId(modLoader)?.let { urlBuilder.addQueryParameter("modLoaderType", it) }
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("x-api-key", apiKey)
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("CurseForge files query failed (HTTP ${response.code})")
            }
            val parsed = json.decodeFromString<CfFilesResponse>(body)
            parsed.data.mapNotNull { file ->
                val url = file.downloadUrl ?: return@mapNotNull null
                val sha1 = file.hashes.firstOrNull { it.algo == 1 }?.value
                RemoteContentVersion(
                    id = file.id.toString(),
                    projectId = file.modId.toString(),
                    versionNumber = file.displayName,
                    fileName = file.fileName,
                    downloadUrl = url,
                    sha1 = sha1,
                    fileSizeBytes = file.fileLength,
                    gameVersions = file.gameVersions,
                    loaders = emptyList(),
                    dependencies = file.dependencies.map { dep ->
                        ContentDependency(
                            projectId = dep.modId.toString(),
                            required = dep.relationType == 3
                        )
                    }
                )
            }
        }
    }
}
