package com.xrezt.vertexlauncher.auth.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class MinecraftXboxLoginRequest(
    val identityToken: String
)

@Serializable
data class MinecraftLoginResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("expires_in") val expiresInSeconds: Long = 86400L,
    @SerialName("token_type") val tokenType: String = "Bearer"
)

@Serializable
private data class EntitlementsResponse(
    val items: List<EntitlementItem> = emptyList()
)

@Serializable
private data class EntitlementItem(
    val name: String = ""
)

@Singleton
class MinecraftAuthClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun loginWithXbox(xsts: XstsSession): MinecraftLoginResponse = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(
            MinecraftXboxLoginRequest(identityToken = "XBL3.0 x=${xsts.userHash};${xsts.xstsToken}")
        )

        val request = Request.Builder()
            .url("https://api.minecraftservices.com/authentication/login_with_xbox")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AuthFlowException("Minecraft authentication failed (HTTP ${response.code}): $body")
            }
            val parsed = json.decodeFromString<MinecraftLoginResponse>(body)
            if (parsed.accessToken.isBlank()) {
                throw AuthFlowException("Minecraft Services returned an empty access token.")
            }
            parsed
        }
    }

    suspend fun checkGameOwnership(mcAccessToken: String): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.minecraftservices.com/entitlements/mcstore")
            .header("Authorization", "Bearer $mcAccessToken")
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext false
            val body = response.body?.string().orEmpty()
            val parsed = runCatching { json.decodeFromString<EntitlementsResponse>(body) }.getOrNull()
                ?: return@withContext false
            parsed.items.any { item ->
                item.name == "product_minecraft" ||
                    item.name == "game_minecraft" ||
                    item.name == "product_minecraft_bedrock" && false
            }
        }
    }
}
