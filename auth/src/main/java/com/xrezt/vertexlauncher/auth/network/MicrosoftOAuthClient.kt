package com.xrezt.vertexlauncher.auth.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class DeviceCodeResponse(
    @SerialName("user_code") val userCode: String,
    @SerialName("device_code") val deviceCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("expires_in") val expiresIn: Int = 900,
    val interval: Int = 5,
    val message: String = ""
)

@Serializable
data class MicrosoftTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresIn: Int = 3600,
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null
)

@Singleton
class MicrosoftOAuthClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    // Standard public desktop/mobile Minecraft client ID for Microsoft OAuth Device Code flow
    // Replace with your registered Azure AD public client ID in production builds.
    val clientId: String = "00000000402b5328"
    private val scope = "XboxLive.signin offline_access"

    suspend fun requestDeviceCode(): DeviceCodeResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", scope)
            .build()

        val request = Request.Builder()
            .url("https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode")
            .post(body)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Microsoft device code error (${response.code}): $raw")
            }
            json.decodeFromString<DeviceCodeResponse>(raw)
        }
    }

    suspend fun pollDeviceCodeToken(deviceCode: String): MicrosoftTokenResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            .add("client_id", clientId)
            .add("device_code", deviceCode)
            .build()

        val request = Request.Builder()
            .url("https://login.microsoftonline.com/consumers/oauth2/v2.0/token")
            .post(body)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            json.decodeFromString<MicrosoftTokenResponse>(raw)
        }
    }

    suspend fun refreshAccessToken(refreshToken: String): MicrosoftTokenResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("scope", scope)
            .build()

        val request = Request.Builder()
            .url("https://login.microsoftonline.com/consumers/oauth2/v2.0/token")
            .post(body)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val parsed = json.decodeFromString<MicrosoftTokenResponse>(raw)
            if (!response.isSuccessful || parsed.accessToken.isBlank()) {
                throw IllegalStateException("Token refresh failed: ${parsed.errorDescription ?: parsed.error ?: response.code}")
            }
            parsed
        }
    }
}
