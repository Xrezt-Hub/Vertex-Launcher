package com.xrezt.vertexlauncher.auth.network

import com.xrezt.vertexlauncher.core.model.CapeInfo
import com.xrezt.vertexlauncher.core.model.SkinVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class MinecraftProfileDto(
    val id: String,
    val name: String,
    val skins: List<MinecraftSkinDto> = emptyList(),
    val capes: List<MinecraftCapeDto> = emptyList()
)

@Serializable
data class MinecraftSkinDto(
    val id: String,
    val state: String,
    val url: String,
    val variant: String = "CLASSIC"
)

@Serializable
data class MinecraftCapeDto(
    val id: String,
    val state: String,
    val url: String,
    val alias: String = ""
)

@Serializable
private data class ActivateCapeRequest(val capeId: String)

data class ResolvedMinecraftProfile(
    val uuid: String,
    val username: String,
    val skinUrl: String?,
    val skinVariant: SkinVariant,
    val capes: List<CapeInfo>,
    val activeCapeId: String?
)

@Singleton
class MinecraftProfileClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val pngMediaType = "image/png".toMediaType()

    suspend fun fetchProfile(minecraftAccessToken: String): ResolvedMinecraftProfile? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("https://api.minecraftservices.com/minecraft/profile")
                .header("Authorization", "Bearer $minecraftAccessToken")
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext null
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw MicrosoftAuthException("Failed to fetch Minecraft profile (${response.code}): $body")
                }
                val dto = json.decodeFromString<MinecraftProfileDto>(body)
                dto.toResolved()
            }
        }

    suspend fun uploadSkin(
        minecraftAccessToken: String,
        skinPngBytes: ByteArray,
        variant: SkinVariant
    ): ResolvedMinecraftProfile = withContext(Dispatchers.IO) {
        val variantWire = if (variant == SkinVariant.SLIM) "slim" else "classic"
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("variant", variantWire)
            .addFormDataPart("file", "skin.png", skinPngBytes.toRequestBody(pngMediaType))
            .build()

        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile/skins")
            .header("Authorization", "Bearer $minecraftAccessToken")
            .post(body)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val respBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw MicrosoftAuthException("Skin upload failed (${response.code}): $respBody")
            }
            json.decodeFromString<MinecraftProfileDto>(respBody).toResolved()
        }
    }

    suspend fun resetSkin(minecraftAccessToken: String): ResolvedMinecraftProfile? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("https://api.minecraftservices.com/minecraft/profile/skins/active")
                .header("Authorization", "Bearer $minecraftAccessToken")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw MicrosoftAuthException("Failed to reset skin (${response.code}).")
                }
            }
            fetchProfile(minecraftAccessToken)
        }

    suspend fun setActiveCape(
        minecraftAccessToken: String,
        capeId: String
    ): ResolvedMinecraftProfile = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile/capes/active")
            .header("Authorization", "Bearer $minecraftAccessToken")
            .put(json.encodeToString(ActivateCapeRequest(capeId)).toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val respBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw MicrosoftAuthException("Failed to equip cape (${response.code}): $respBody")
            }
            json.decodeFromString<MinecraftProfileDto>(respBody).toResolved()
        }
    }

    suspend fun hideCape(minecraftAccessToken: String): ResolvedMinecraftProfile? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("https://api.minecraftservices.com/minecraft/profile/capes/active")
                .header("Authorization", "Bearer $minecraftAccessToken")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw MicrosoftAuthException("Failed to hide cape (${response.code}).")
                }
            }
            fetchProfile(minecraftAccessToken)
        }

    private fun MinecraftProfileDto.toResolved(): ResolvedMinecraftProfile {
        val activeSkin = skins.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) } ?: skins.firstOrNull()
        val mappedCapes = capes.map {
            CapeInfo(id = it.id, state = it.state, url = it.url, alias = it.alias)
        }
        val activeCape = mappedCapes.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }
        return ResolvedMinecraftProfile(
            uuid = id,
            username = name,
            skinUrl = activeSkin?.url,
            skinVariant = if (activeSkin?.variant.equals("SLIM", ignoreCase = true)) SkinVariant.SLIM else SkinVariant.CLASSIC,
            capes = mappedCapes,
            activeCapeId = activeCape?.id
        )
    }
}
