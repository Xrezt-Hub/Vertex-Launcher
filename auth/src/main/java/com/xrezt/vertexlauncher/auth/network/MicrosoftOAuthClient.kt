package com.xrezt.vertexlauncher.auth.network

import android.net.Uri
import com.xrezt.vertexlauncher.auth.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Serializable
data class DeviceCodeResponse(
    @SerialName("user_code") val userCode: String,
    @SerialName("device_code") val deviceCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("expires_in") val expiresInSeconds: Int,
    @SerialName("interval") val intervalSeconds: Int = 5,
    @SerialName("message") val message: String = ""
)

@Serializable
data class MicrosoftTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresInSeconds: Long = 3600L,
    @SerialName("error") val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null
)

data class MicrosoftAuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
    val isMicrosoftOnlineToken: Boolean
)

class AuthFlowException(message: String, cause: Throwable? = null) : IOException(message, cause)

@Singleton
class MicrosoftOAuthClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        private const val MS_ONLINE_TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        private const val MS_ONLINE_SCOPE = "XboxLive.signin offline_access"

        const val LIVE_CLIENT_ID = "00000000402b5328"
        const val LIVE_REDIRECT_URI = "https://login.live.com/oauth20_desktop.srf"
        private const val LIVE_AUTHORIZE_URL = "https://login.live.com/oauth20_authorize.srf"
        private const val LIVE_TOKEN_URL = "https://login.live.com/oauth20_token.srf"
        private const val LIVE_SCOPE = "service::user.auth.xboxlive.com::MBI_SSL"
    }

    private val azureClientId: String
        get() = BuildConfig.MS_AZURE_CLIENT_ID

    suspend fun requestDeviceCode(): DeviceCodeResponse = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", azureClientId)
            .add("scope", MS_ONLINE_SCOPE)
            .build()

        val request = Request.Builder()
            .url(DEVICE_CODE_URL)
            .post(form)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AuthFlowException("Device code request failed (HTTP ${response.code}): $body")
            }
            json.decodeFromString<DeviceCodeResponse>(body)
        }
    }

    suspend fun pollDeviceCodeToken(
        deviceCode: DeviceCodeResponse,
        onStatusUpdate: (String) -> Unit = {}
    ): MicrosoftAuthTokens {
        val deadline = System.currentTimeMillis() + (deviceCode.expiresInSeconds * 1000L)
        var intervalMs = (deviceCode.intervalSeconds.coerceAtLeast(3)) * 1000L

        while (coroutineContext.isActive && System.currentTimeMillis() < deadline) {
            delay(intervalMs)

            val tokenResponse = withContext(Dispatchers.IO) {
                val form = FormBody.Builder()
                    .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                    .add("client_id", azureClientId)
                    .add("device_code", deviceCode.deviceCode)
                    .build()

                val request = Request.Builder()
                    .url(MS_ONLINE_TOKEN_URL)
                    .post(form)
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    json.decodeFromString<MicrosoftTokenResponse>(body)
                }
            }

            when (tokenResponse.error) {
                null -> {
                    if (tokenResponse.accessToken.isNotBlank()) {
                        return MicrosoftAuthTokens(
                            accessToken = tokenResponse.accessToken,
                            refreshToken = tokenResponse.refreshToken,
                            expiresInSeconds = tokenResponse.expiresInSeconds,
                            isMicrosoftOnlineToken = true
                        )
                    }
                    throw AuthFlowException("Microsoft returned an empty access token.")
                }
                "authorization_pending" -> onStatusUpdate("Waiting for Microsoft sign-in confirmation...")
                "slow_down" -> {
                    intervalMs += 5_000L
                    onStatusUpdate("Polling slowed by Microsoft; waiting...")
                }
                "authorization_declined" -> throw AuthFlowException("Sign-in was cancelled by the user.")
                "expired_token" -> throw AuthFlowException("Device code expired. Please request a new code.")
                else -> throw AuthFlowException(
                    tokenResponse.errorDescription ?: "Microsoft OAuth error: ${tokenResponse.error}"
                )
            }
        }
        throw AuthFlowException("Device code timed out before sign-in completed.")
    }

    fun buildBrowserAuthorizeUrl(): String {
        return LIVE_AUTHORIZE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", LIVE_CLIENT_ID)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", LIVE_SCOPE)
            .addQueryParameter("redirect_uri", LIVE_REDIRECT_URI)
            .addQueryParameter("prompt", "select_account")
            .build()
            .toString()
    }

    fun extractCodeFromRedirectUrl(redirectUrl: String): String? {
        val uri = runCatching { Uri.parse(redirectUrl) }.getOrNull() ?: return null
        return uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
    }

    suspend fun exchangeBrowserAuthCode(code: String): MicrosoftAuthTokens = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", LIVE_CLIENT_ID)
            .add("code", code)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", LIVE_REDIRECT_URI)
            .add("scope", LIVE_SCOPE)
            .build()

        val request = Request.Builder()
            .url(LIVE_TOKEN_URL)
            .post(form)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val parsed = json.decodeFromString<MicrosoftTokenResponse>(body)
            if (!response.isSuccessful || parsed.accessToken.isBlank()) {
                throw AuthFlowException(
                    parsed.errorDescription ?: "Browser OAuth exchange failed (HTTP ${response.code})"
                )
            }
            MicrosoftAuthTokens(
                accessToken = parsed.accessToken,
                refreshToken = parsed.refreshToken,
                expiresInSeconds = parsed.expiresInSeconds,
                isMicrosoftOnlineToken = false
            )
        }
    }

    suspend fun refreshToken(
        refreshToken: String,
        isMicrosoftOnlineToken: Boolean
    ): MicrosoftAuthTokens = withContext(Dispatchers.IO) {
        val (url, form) = if (isMicrosoftOnlineToken) {
            MS_ONLINE_TOKEN_URL to FormBody.Builder()
                .add("client_id", azureClientId)
                .add("refresh_token", refreshToken)
                .add("grant_type", "refresh_token")
                .add("scope", MS_ONLINE_SCOPE)
                .build()
        } else {
            LIVE_TOKEN_URL to FormBody.Builder()
                .add("client_id", LIVE_CLIENT_ID)
                .add("refresh_token", refreshToken)
                .add("grant_type", "refresh_token")
                .add("redirect_uri", LIVE_REDIRECT_URI)
                .add("scope", LIVE_SCOPE)
                .build()
        }

        val request = Request.Builder().url(url).post(form).build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val parsed = json.decodeFromString<MicrosoftTokenResponse>(body)
            if (!response.isSuccessful || parsed.accessToken.isBlank()) {
                throw AuthFlowException(
                    parsed.errorDescription ?: "Failed to refresh Microsoft session (HTTP ${response.code}). Please sign in again."
                )
            }
            MicrosoftAuthTokens(
                accessToken = parsed.accessToken,
                refreshToken = parsed.refreshToken.ifBlank { refreshToken },
                expiresInSeconds = parsed.expiresInSeconds,
                isMicrosoftOnlineToken = isMicrosoftOnlineToken
            )
        }
    }
}
