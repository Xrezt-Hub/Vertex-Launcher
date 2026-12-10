package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AccountType {
    MICROSOFT,
    DEMO
}

@Serializable
data class CapeInfo(
    val id: String,
    val state: String,
    val url: String,
    val alias: String
)

@Serializable
data class SkinInfo(
    val id: String,
    val state: String,
    val url: String,
    val variant: String = "CLASSIC"
)

@Serializable
data class MinecraftAccount(
    val uuid: String,
    val username: String,
    val accountType: AccountType,
    val accessToken: String,
    val refreshToken: String,
    val xuid: String = "",
    val tokenExpiresAtEpochMs: Long = 0L,
    val ownsMinecraft: Boolean = false,
    val skinUrl: String? = null,
    val skinVariant: String = "CLASSIC",
    val capes: List<CapeInfo> = emptyList(),
    val activeCapeId: String? = null,
    val lastRefreshedEpochMs: Long = System.currentTimeMillis()
) {
    val isTokenExpired: Boolean
        get() = accountType == AccountType.MICROSOFT &&
            System.currentTimeMillis() >= (tokenExpiresAtEpochMs - 120_000L)

    val formattedUuid: String
        get() = if (uuid.length == 32) {
            "${uuid.substring(0, 8)}-${uuid.substring(8, 12)}-${uuid.substring(12, 16)}-${uuid.substring(16, 20)}-${uuid.substring(20)}"
        } else uuid
}
