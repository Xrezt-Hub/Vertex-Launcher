package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AccountType {
    MICROSOFT,
    DEMO
}

@Serializable
enum class SkinVariant(val apiValue: String) {
    CLASSIC("classic"),
    SLIM("slim");

    companion object {
        fun fromApi(value: String?): SkinVariant =
            if (value.equals("slim", ignoreCase = true)) SLIM else CLASSIC
    }
}

@Serializable
data class MinecraftCape(
    val id: String,
    val state: String,
    val url: String,
    val alias: String
)

@Serializable
data class MinecraftAccount(
    val uuid: String,
    val username: String,
    val accountType: AccountType,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochMillis: Long,
    val ownsJavaEdition: Boolean,
    val isMicrosoftOnlineToken: Boolean = true,
    val skinUrl: String? = null,
    val skinVariant: SkinVariant = SkinVariant.CLASSIC,
    val capes: List<MinecraftCape> = emptyList(),
    val activeCapeId: String? = null,
    val isSelected: Boolean = false
) {
    val isTokenExpired: Boolean
        get() = System.currentTimeMillis() >= (expiresAtEpochMillis - 120_000L)

    val formattedUuid: String
        get() {
            val raw = uuid.replace("-", "")
            if (raw.length != 32) return uuid
            return "${raw.substring(0, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}-${raw.substring(16, 20)}-${raw.substring(20)}"
        }
}
