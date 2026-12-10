package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AccountType {
    MICROSOFT,
    DEMO
}

@Serializable
enum class SkinVariant {
    CLASSIC,
    SLIM
}

@Serializable
data class CapeInfo(
    val id: String,
    val state: String,
    val url: String,
    val alias: String
)

@Serializable
data class Account(
    val id: String,
    val username: String,
    val uuid: String,
    val type: AccountType,
    val ownsMinecraft: Boolean,
    val skinUrl: String? = null,
    val skinVariant: SkinVariant = SkinVariant.CLASSIC,
    val capes: List<CapeInfo> = emptyList(),
    val activeCapeId: String? = null,
    val accessTokenExpiresAtEpochMs: Long = 0L,
    val isActive: Boolean = false
) {
    val isTokenExpired: Boolean
        get() = type == AccountType.MICROSOFT &&
            System.currentTimeMillis() >= (accessTokenExpiresAtEpochMs - TOKEN_EXPIRY_BUFFER_MS)

    val formattedUuid: String
        get() {
            val clean = uuid.replace("-", "")
            if (clean.length != 32) return uuid
            return "${clean.substring(0, 8)}-${clean.substring(8, 12)}-${clean.substring(12, 16)}-${clean.substring(16, 20)}-${clean.substring(20, 32)}"
        }

    companion object {
        private const val TOKEN_EXPIRY_BUFFER_MS = 120_000L

        fun demoAccount(): Account = Account(
            id = "demo-account",
            username = "Player",
            uuid = "00000000000000000000000000000000",
            type = AccountType.DEMO,
            ownsMinecraft = false,
            isActive = false
        )
    }
}
