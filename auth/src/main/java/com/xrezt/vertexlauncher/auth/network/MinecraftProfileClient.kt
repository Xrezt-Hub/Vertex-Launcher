package com.xrezt.vertexlauncher.auth.network

import com.xrezt.vertexlauncher.core.model.MinecraftCape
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
data class MinecraftProfileResponse(
    val id: String = "",
    val name: String = "",
    val skins: List<MinecraftSkinDto> = emptyList(),
    val capes: List<MinecraftCapeDto> = emptyList()
)

@Serializable
data class MinecraftSkinDto(
    val id: String = "",
    val state: String = "",
    val url: String = "",
    val variant: String = "CLASSIC"
)

@Serializable
data class MinecraftCapeDto(
    val id: String = "",
    val state: String = "",
    val url: String = "",
    val alias: String = ""
)

@Serializable
private data class ChangeSkinUrlRequest(
    val variant: String,
    val url: String
)

@Serializable
private data class ActivateCapeRequest(
    val capeId: String
)

data class PlayerProfileInfo(
    val uuid: String,
    val username: String,
    val activeSkinUrl: String?,
    val skinVariant: SkinVariant,
    val capes: List<MinecraftCape>,
    val activeCapeId: String?
)

@Singleton
class MinecraftProfileClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val pngMediaType = "image/png".toMediaType()

    suspend fun fetchProfile(mcAccessToken: String): PlayerProfileInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile")
            .header("Authorization", "Bearer $mcAccessToken")
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AuthFlowException("Failed to fetch Minecraft profile (HTTP ${response.code}): $body")
            }
            val dto = json.decodeFromString<MinecraftProfileResponse>(body)
            val activeSkin = dto.skins.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }
                ?: dto.skins.firstOrNull()
            val capes = dto.capes.map {
                MinecraftCape(id = it.id, state = it.state, url = it.url, alias = it.alias)
            }
            val activeCape = capes.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }

            PlayerProfileInfo(
                uuid = dto.id,
                username = dto.name,
                activeSkinUrl = activeSkin?.url,
                skinVariant = SkinVariant.fromApi(activeSkin?.variant),
                capes = capes,
                activeCapeId = activeCape?.id
            )
        }
    }

    suspend fun uploadSkinPng(
        mcAccessToken: String,
        variant: SkinVariant,
        pngBytes: ByteArray
    ): PlayerProfileInfo = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("variant", variant.apiValue)
            .addFormDataPart(
                name = "file",
                filename = "skin.png",
                body = pngBytes.toRequestBody(pngMediaType)
            )
            .build()

        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile/skins")
            .header("Authorization", "Bearer $mcAccessToken")
            .post(body)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AuthFlowException("Skin upload failed (HTTP ${response.code}): $text")
            }
        }
        fetchProfile(mcAccessToken)
            ?: throw AuthFlowException("Skin uploaded, but profile could not be reloaded.")
    }

    suspend fun setSkinFromUrl(
        mcAccessToken: String,
        variant: SkinVariant,
        skinUrl: String
    ): PlayerProfileInfo = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(
            ChangeSkinUrlRequest(variant = variant.apiValue, url = skinUrl)
        )
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile/skins")
            .header("Authorization", "Bearer $mcAccessToken")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AuthFlowException("Skin URL change failed (HTTP ${response.code}): $text")
            }
        }
        fetchProfile(mcAccessToken)
            ?: throw AuthFlowException("Skin changed, but profile could not be reloaded.")
    }

    suspend fun resetSkin(mcAccessToken: String): PlayerProfileInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile/skins/active")
            .header("Authorization", "Bearer $mcAccessToken")
            .delete()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 204) {
                throw AuthFlowException("Skin reset failed (HTTP ${response.code}).")
            }
        }
        fetchProfile(mcAccessToken)
            ?: throw AuthFlowException("Skin reset, but profile could not be reloaded.")
    }

    suspend fun setActiveCape(mcAccessToken: String, capeId: String?): PlayerProfileInfo =
        withContext(Dispatchers.IO) {
            val request = if (capeId.isNullOrBlank()) {
                Request.Builder()
                    .url("https://api.minecraftservices.com/minecraft/profile/capes/active")
                    .header("Authorization", "Bearer $mcAccessToken")
                    .delete()
                    .build()
            } else {
                val payload = json.encodeToString(ActivateCapeRequest(capeId = capeId))
                Request.Builder()
                    .url("https://api.minecraftservices.com/minecraft/profile/capes/active")
                    .header("Authorization", "Bearer $mcAccessToken")
                    .put(payload.toRequestBody(jsonMediaType))
                    .build()
            }

            httpClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful && response.code != 204) {
                    throw AuthFlowException("Cape update failed (HTTP ${response.code}): $text")
                }
            }
            fetchProfile(mcAccessToken)
                ?: throw AuthFlowException("Cape updated, but profile could not be reloaded.")
        }
}
