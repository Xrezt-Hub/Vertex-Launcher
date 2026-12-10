package com.xrezt.vertexlauncher.auth.network

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class DeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("expires_in") val expiresInSeconds: Int,
    @SerialName("interval") val intervalSeconds: Int = 5,
    @SerialName("message") val message: String = ""
)

@Serializable
data class MicrosoftTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresInSeconds: Long = 3600,
    @SerialName("token_type") val tokenType: String = "Bearer"
)

@Serializable
private data class OAuthErrorResponse(
    val error: String = "",
    @SerialName("error_description") val errorDescription: String = ""
)

data class PkceSession(
    val codeVerifier: String,
    val codeChallenge: String,
    val state: String,
    val authorizeUrl: String
)

class MicrosoftAuthException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Singleton
class MicrosoftOAuthClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val DEVICE_CODE_ENDPOINT =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        private const val TOKEN_ENDPOINT =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        private const val AUTHORIZE_ENDPOINT =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize"
        const val REDIRECT_URI = "vertexlauncher://auth/callback"
        const val OAUTH_SCOPE = "XboxLive.signin offline_access"

        fun createPkceChallenge(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        fun generateRandomUrlSafe(byteLength: Int = 32): String {
            val bytes = ByteArray(byteLength)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }

    fun createBrowserPkceSession(clientId: String): PkceSession {
        val verifier = generateRandomUrlSafe(48)
        val challenge = createPkceChallenge(verifier)
        val state = generateRandomUrlSafe(16)
        val uri = Uri.parse(AUTHORIZE_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_mode", "query")
            .appendQueryParameter("scope", OAUTH_SCOPE)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("prompt", "select_account")
            .build()
        return PkceSession(
            codeVerifier = verifier,
            codeChallenge = challenge,
            state = state,
            authorizeUrl = uri.toString()
        )
    }

    suspend fun requestDeviceCode(clientId: String): DeviceCodeResponse = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", OAUTH_SCOPE)
            .build()
        val request = Request.Builder()
            .url(DEVICE_CODE_ENDPOINT)
            .post(form)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val err = runCatching { json.decodeFromString<OAuthErrorResponse>(bodyStr) }.getOrNull()
                throw MicrosoftAuthException(
                    "Device code request failed (${response.code}): ${err?.errorDescription?.ifBlank { bodyStr } ?: bodyStr}"
                )
            }
            json.decodeFromString(bodyStr)
        }
    }

    suspend fun pollDeviceCodeToken(
        clientId: String,
        deviceCode: DeviceCodeResponse
    ): MicrosoftTokenResponse = withContext(Dispatchers.IO) {
        var pollIntervalMs = deviceCode.intervalSeconds.coerceAtLeast(3) * 1000L
        val deadline = System.currentTimeMillis() + (deviceCode.expiresInSeconds * 1000L)

        while (System.currentTimeMillis() < deadline) {
            delay(pollIntervalMs)
            val form = FormBody.Builder()
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .add("client_id", clientId)
                .add("device_code", deviceCode.deviceCode)
                .build()
            val request = Request.Builder()
                .url(TOKEN_ENDPOINT)
                .post(form)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    return@withContext json.decodeFromString<MicrosoftTokenResponse>(bodyStr)
                }
                val err = runCatching { json.decodeFromString<OAuthErrorResponse>(bodyStr) }.getOrNull()
                when (err?.error) {
                    "authorization_pending" -> Unit
                    "slow_down" -> pollIntervalMs += 5000L
                    "authorization_declined" -> throw MicrosoftAuthException("Sign-in was cancelled by the user.")
                    "expired_token" -> throw MicrosoftAuthException("Device code expired. Please try signing in again.")
                    else -> throw MicrosoftAuthException(
                        "Microsoft token polling failed (${response.code}): ${err?.errorDescription?.ifBlank { bodyStr } ?: bodyStr}"
                    )
                }
            }
        }
        throw MicrosoftAuthException("Microsoft sign-in timed out before completion.")
    }

    suspend fun exchangeAuthorizationCode(
        clientId: String,
        authorizationCode: String,
        codeVerifier: String
    ): MicrosoftTokenResponse = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "authorization_code")
            .add("code", authorizationCode)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", codeVerifier)
            .add("scope", OAUTH_SCOPE)
            .build()
        executeTokenRequest(form)
    }

    suspend fun refreshAccessToken(
        clientId: String,
        refreshToken: String
    ): MicrosoftTokenResponse = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("scope", OAUTH_SCOPE)
            .build()
        executeTokenRequest(form)
    }

    private fun executeTokenRequest(form: FormBody): MicrosoftTokenResponse {
        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .post(form)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val err = runCatching { json.decodeFromString<OAuthErrorResponse>(bodyStr) }.getOrNull()
                throw MicrosoftAuthException(
                    "Token exchange failed (${response.code}): ${err?.errorDescription?.ifBlank { bodyStr } ?: bodyStr}"
                )
            }
            return json.decodeFromString(bodyStr)
        }
    }
}
