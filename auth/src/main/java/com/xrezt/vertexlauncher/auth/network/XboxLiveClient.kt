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
private data class XboxTokenResponse(
    @SerialName("Token") val token: String = "",
    @SerialName("DisplayClaims") val displayClaims: XboxDisplayClaims? = null,
    @SerialName("XErr") val xErr: Long? = null,
    @SerialName("Message") val message: String? = null
)

@Serializable
private data class XboxDisplayClaims(
    val xui: List<XboxXuiClaim> = emptyList()
)

@Serializable
private data class XboxXuiClaim(
    val uhs: String = ""
)

data class XstsSession(
    val userHash: String,
    val xstsToken: String
)

@Singleton
class XboxLiveClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun authenticateAndAuthorize(
        msAccessToken: String,
        isMicrosoftOnlineToken: Boolean
    ): XstsSession = withContext(Dispatchers.IO) {
        val xblToken = authenticateXboxLive(msAccessToken, isMicrosoftOnlineToken)
        authorizeXsts(xblToken)
    }

    private fun authenticateXboxLive(
        msAccessToken: String,
        isMicrosoftOnlineToken: Boolean
    ): String {
        val rpsTicket = if (isMicrosoftOnlineToken) "d=$msAccessToken" else msAccessToken
        val payload = json.encodeToString(
            XblAuthRequest(properties = XblAuthProperties(rpsTicket = rpsTicket))
        )

        val request = Request.Builder()
            .url("https://user.auth.xboxlive.com/user/authenticate")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AuthFlowException("Xbox Live authentication failed (HTTP ${response.code}): $body")
            }
            val parsed = json.decodeFromString<XboxTokenResponse>(body)
            if (parsed.token.isBlank()) {
                throw AuthFlowException("Xbox Live returned an empty token.")
            }
            return parsed.token
        }
    }

    private fun authorizeXsts(xblToken: String): XstsSession {
        val payload = json.encodeToString(
            XstsAuthRequest(properties = XstsAuthProperties(userTokens = listOf(xblToken)))
        )

        val request = Request.Builder()
            .url("https://xsts.auth.xboxlive.com/xsts/authorize")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val parsed = runCatching { json.decodeFromString<XboxTokenResponse>(body) }.getOrNull()

            if (!response.isSuccessful) {
                val friendlyError = when (parsed?.xErr) {
                    2148916233L -> "This Microsoft account does not have an Xbox profile yet. Sign in at xbox.com once to create one."
                    2148916235L -> "Xbox Live is not available in your country/region."
                    2148916236L, 2148916237L -> "Adult identity verification is required on xbox.com."
                    2148916238L -> "Child accounts must be added to a Microsoft Family group before signing in."
                    else -> parsed?.message?.takeIf { it.isNotBlank() }
                        ?: "XSTS authorization failed (HTTP ${response.code})."
                }
                throw AuthFlowException(friendlyError)
            }

            val token = parsed?.token.orEmpty()
            val userHash = parsed?.displayClaims?.xui?.firstOrNull()?.uhs.orEmpty()
            if (token.isBlank() || userHash.isBlank()) {
                throw AuthFlowException("XSTS response did not include required token or user hash.")
            }
            return XstsSession(userHash = userHash, xstsToken = token)
        }
    }
}
