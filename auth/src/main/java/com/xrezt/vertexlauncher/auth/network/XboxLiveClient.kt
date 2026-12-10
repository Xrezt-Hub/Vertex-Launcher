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

data class XboxTokenResult(
    val token: String,
    val userHash: String
)

@Serializable
private data class XblAuthRequest(
    @SerialName("Properties") val properties: XblAuthProperties,
    @SerialName("RelyingParty") val relyingParty: String = "http://auth.xboxlive.com",
    @SerialName("TokenType") val tokenType: String = "JWT"
)

@Serializable
private data class XblAuthProperties(
    @SerialName("AuthMethod") val authMethod: String = "RPS",
    @SerialName("SiteName") val siteName: String = "user.auth.xboxlive.com",
    @SerialName("RpsTicket") val rpsTicket: String
)

@Serializable
private data class XstsAuthRequest(
    @SerialName("Properties") val properties: XstsAuthProperties,
    @SerialName("RelyingParty") val relyingParty: String = "rp://api.minecraftservices.com/",
    @SerialName("TokenType") val tokenType: String = "JWT"
)

@Serializable
private data class XstsAuthProperties(
    @SerialName("SandboxId") val sandboxId: String = "RETAIL",
    @SerialName("UserTokens") val userTokens: List<String>
)

@Serializable
private data class XboxAuthResponse(
    @SerialName("Token") val token: String,
    @SerialName("DisplayClaims") val displayClaims: XboxDisplayClaims
)

@Serializable
private data class XboxDisplayClaims(
    @SerialName("xui") val xui: List<XboxXuiClaim>
)

@Serializable
private data class XboxXuiClaim(
    @SerialName("uhs") val uhs: String
)

@Serializable
private data class XstsErrorResponse(
    @SerialName("XErr") val xErr: Long = 0L,
    @SerialName("Message") val message: String = ""
)

@Singleton
class XboxLiveClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun authenticateXboxLive(microsoftAccessToken: String): XboxTokenResult =
        withContext(Dispatchers.IO) {
            val payload = XblAuthRequest(
                properties = XblAuthProperties(rpsTicket = "d=$microsoftAccessToken")
            )
            val request = Request.Builder()
                .url("https://user.auth.xboxlive.com/user/authenticate")
                .header("Accept", "application/json")
                .post(json.encodeToString(payload).toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw MicrosoftAuthException("Xbox Live authentication failed (${response.code}): $body")
                }
                val parsed = json.decodeFromString<XboxAuthResponse>(body)
                val uhs = parsed.displayClaims.xui.firstOrNull()?.uhs
                    ?: throw MicrosoftAuthException("Xbox Live response missing user hash (uhs).")
                XboxTokenResult(token = parsed.token, userHash = uhs)
            }
        }

    suspend fun authorizeXsts(xblToken: String): XboxTokenResult =
        withContext(Dispatchers.IO) {
            val payload = XstsAuthRequest(
                properties = XstsAuthProperties(userTokens = listOf(xblToken))
            )
            val request = Request.Builder()
                .url("https://xsts.auth.xboxlive.com/xsts/authorize")
                .header("Accept", "application/json")
                .post(json.encodeToString(payload).toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val xErr = runCatching { json.decodeFromString<XstsErrorResponse>(body) }.getOrNull()?.xErr
                    val friendlyMessage = when (xErr) {
                        2148916233L -> "This Microsoft account does not have an Xbox profile. Sign in at xbox.com once to create a Gamertag."
                        2148916235L -> "Xbox Live is not available in your account's region."
                        2148916236L, 2148916237L -> "This account requires adult age verification on xbox.com."
                        2148916238L -> "Child accounts must be added to a Microsoft Family group before signing in."
                        else -> "XSTS authorization failed (${response.code}): $body"
                    }
                    throw MicrosoftAuthException(friendlyMessage)
                }
                val parsed = json.decodeFromString<XboxAuthResponse>(body)
                val uhs = parsed.displayClaims.xui.firstOrNull()?.uhs
                    ?: throw MicrosoftAuthException("XSTS response missing user hash (uhs).")
                XboxTokenResult(token = parsed.token, userHash = uhs)
            }
        }
}
