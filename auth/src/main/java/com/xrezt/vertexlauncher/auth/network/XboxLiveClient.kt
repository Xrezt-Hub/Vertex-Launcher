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
    @SerialName("DisplayClaims") val displayClaims: DisplayClaims = DisplayClaims(),
    @SerialName("XErr") val xErr: Long? = null,
    @SerialName("Message") val message: String? = null
)

@Serializable
private data class DisplayClaims(
    val xui: List<XuiClaim> = emptyList()
)

@Serializable
private data class XuiClaim(
    val uhs: String = ""
)

data class XstsSession(
    val xstsToken: String,
    val userHash: String
)

@Singleton
class XboxLiveClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun authenticate(microsoftAccessToken: String): XstsSession = withContext(Dispatchers.IO) {
        val xblPayload = XblAuthRequest(
            properties = XblAuthProperties(rpsTicket = "d=$microsoftAccessToken")
        )
        val xblReq = Request.Builder()
            .url("https://user.auth.xboxlive.com/user/authenticate")
            .header("Accept", "application/json")
            .post(json.encodeToString(xblPayload).toRequestBody(jsonMedia))
            .build()

        val xblResp = httpClient.newCall(xblReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Xbox Live auth failed (${resp.code}): $raw")
            }
            json.decodeFromString<XboxTokenResponse>(raw)
        }

        val xstsPayload = XstsAuthRequest(
            properties = XstsAuthProperties(userTokens = listOf(xblResp.token))
        )
        val xstsReq = Request.Builder()
            .url("https://xsts.auth.xboxlive.com/xsts/authorize")
            .header("Accept", "application/json")
            .post(json.encodeToString(xstsPayload).toRequestBody(jsonMedia))
            .build()

        val xstsResp = httpClient.newCall(xstsReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val parsed = runCatching { json.decodeFromString<XboxTokenResponse>(raw) }.getOrNull()
            if (!resp.isSuccessful || parsed == null) {
                val friendly = when (parsed?.xErr) {
                    2148916233L -> "This Microsoft account has no Xbox profile. Sign into xbox.com once to create a gamertag."
                    2148916235L -> "Xbox Live is unavailable in this region."
                    2148916238L -> "Child accounts must be added to a Microsoft Family group with multiplayer permissions."
                    else -> parsed?.message ?: "XSTS authorization failed (${resp.code})"
                }
                throw IllegalStateException(friendly)
            }
            parsed
        }

        val uhs = xstsResp.displayClaims.xui.firstOrNull()?.uhs
            ?: xblResp.displayClaims.xui.firstOrNull()?.uhs
            ?: throw IllegalStateException("Missing Xbox user hash (uhs).")

        XstsSession(xstsToken = xstsResp.token, userHash = uhs)
    }
}
