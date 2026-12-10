package com.xrezt.vertexlauncher.auth.network

import com.xrezt.vertexlauncher.core.model.CapeInfo
import com.xrezt.vertexlauncher.core.model.SkinInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class McXboxLoginRequest(
    val identityToken: String
)

@Serializable
data class McXboxLoginResponse(
    val username: String = "",
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("expires_in") val expiresIn: Int = 86400
)

@Serializable
private data class EntitlementsResponse(
    val items: List<EntitlementItem> = emptyList()
)

@Serializable
private data class EntitlementItem(
    val name: String = ""
)

@Serializable
data class MinecraftProfileResponse(
    val id: String = "",
    val name: String = "",
    val skins: List<SkinInfo> = emptyList(),
    val capes: List<CapeInfo> = emptyList()
)

@Singleton
class MinecraftAuthClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun loginWithXbox(xsts: XstsSession): McXboxLoginResponse = withContext(Dispatchers.IO) {
        val payload = McXboxLoginRequest(identityToken = "XBL3.0 x=${xsts.userHash};${xsts.xstsToken}")
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/authentication/login_with_xbox")
            .post(json.encodeToString(payload).toRequestBody(jsonMedia))
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Minecraft services login failed (${resp.code}): $raw")
            }
            json.decodeFromString<McXboxLoginResponse>(raw)
        }
    }

    suspend fun verifyGameOwnership(mcAccessToken: String): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/entitlements/mcstore")
            .header("Authorization", "Bearer $mcAccessToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext false
            val parsed = json.decodeFromString<EntitlementsResponse>(resp.body?.string().orEmpty())
            parsed.items.any { it.name == "product_minecraft" || it.name == "game_minecraft" }
        }
    }

    suspend fun fetchProfile(mcAccessToken: String): MinecraftProfileResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile")
            .header("Authorization", "Bearer $mcAccessToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Could not fetch Minecraft profile (${resp.code}). Confirm this account owns Minecraft: Java Edition.")
            }
            json.decodeFromString<MinecraftProfileResponse>(raw)
        }
    }

    suspend fun uploadSkinFile(mcAccessToken: String, skinFile: File, variant: String = "classic"): MinecraftProfileResponse =
        withContext(Dispatchers.IO) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("variant", variant.lowercase())
                .addFormDataPart("file", skinFile.name, skinFile.asRequestBody("image/png".toMediaType()))
                .build()

            val request = Request.Builder()
                .url("https://api.minecraftservices.com/minecraft/profile/skins")
                .header("Authorization", "Bearer $mcAccessToken")
                .post(body)
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Skin upload failed (${resp.code}): $raw")
                }
                json.decodeFromString<MinecraftProfileResponse>(raw)
            }
        }

    suspend fun setActiveCape(mcAccessToken: String, capeId: String?): MinecraftProfileResponse =
        withContext(Dispatchers.IO) {
            val request = if (capeId != null) {
                val payload = """{"capeId":"$capeId"}"""
                Request.Builder()
                    .url("https://api.minecraftservices.com/minecraft/profile/capes/active")
                    .header("Authorization", "Bearer $mcAccessToken")
                    .put(payload.toRequestBody(jsonMedia))
                    .build()
            } else {
                Request.Builder()
                    .url("https://api.minecraftservices.com/minecraft/profile/capes/active")
                    .header("Authorization", "Bearer $mcAccessToken")
                    .delete()
                    .build()
            }

            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Cape update failed (${resp.code}): $raw")
                }
                json.decodeFromString<MinecraftProfileResponse>(raw)
            }
        }
}
