package com.xrezt.vertexlauncher.auth.repository

import com.xrezt.vertexlauncher.auth.network.AuthFlowException
import com.xrezt.vertexlauncher.auth.network.DeviceCodeResponse
import com.xrezt.vertexlauncher.auth.network.MicrosoftAuthTokens
import com.xrezt.vertexlauncher.auth.network.MicrosoftOAuthClient
import com.xrezt.vertexlauncher.auth.network.MinecraftAuthClient
import com.xrezt.vertexlauncher.auth.network.MinecraftProfileClient
import com.xrezt.vertexlauncher.auth.network.XboxLiveClient
import com.xrezt.vertexlauncher.auth.storage.EncryptedAccountVault
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.AccountType
import com.xrezt.vertexlauncher.core.model.MinecraftAccount
import com.xrezt.vertexlauncher.core.model.SkinVariant
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class LaunchSession(
    val account: MinecraftAccount,
    val isDemoMode: Boolean,
    val isOfflineOwnerMode: Boolean
)

@Singleton
class AuthRepository @Inject constructor(
    private val msOAuthClient: MicrosoftOAuthClient,
    private val xboxLiveClient: XboxLiveClient,
    private val minecraftAuthClient: MinecraftAuthClient,
    private val profileClient: MinecraftProfileClient,
    private val vault: EncryptedAccountVault,
    private val logBus: LogBus
) {
    val accounts: StateFlow<List<MinecraftAccount>> = vault.accounts

    fun getSelectedAccount(): MinecraftAccount? = vault.getSelected()

    fun selectAccount(uuid: String) = vault.select(uuid)

    fun removeAccount(uuid: String) = vault.remove(uuid)

    fun buildBrowserLoginUrl(): String = msOAuthClient.buildBrowserAuthorizeUrl()

    fun extractBrowserAuthCode(redirectUrl: String): String? =
        msOAuthClient.extractCodeFromRedirectUrl(redirectUrl)

    suspend fun startDeviceCodeFlow(): DeviceCodeResponse {
        logBus.info("Auth", "Requesting Microsoft OAuth device code...")
        return msOAuthClient.requestDeviceCode()
    }

    suspend fun completeDeviceCodeLogin(
        deviceCode: DeviceCodeResponse,
        onStatusUpdate: (String) -> Unit = {}
    ): MinecraftAccount {
        val msTokens = msOAuthClient.pollDeviceCodeToken(deviceCode, onStatusUpdate)
        onStatusUpdate("Authenticating with Xbox Live & Minecraft Services...")
        return finalizeMicrosoftLogin(msTokens)
    }

    suspend fun completeBrowserCodeLogin(
        authCode: String,
        onStatusUpdate: (String) -> Unit = {}
    ): MinecraftAccount {
        onStatusUpdate("Exchanging Microsoft authorization code...")
        val msTokens = msOAuthClient.exchangeBrowserAuthCode(authCode)
        onStatusUpdate("Authenticating with Xbox Live & Minecraft Services...")
        return finalizeMicrosoftLogin(msTokens)
    }

    private suspend fun finalizeMicrosoftLogin(msTokens: MicrosoftAuthTokens): MinecraftAccount {
        val xsts = xboxLiveClient.authenticateAndAuthorize(
            msAccessToken = msTokens.accessToken,
            isMicrosoftOnlineToken = msTokens.isMicrosoftOnlineToken
        )
        val mcAuth = minecraftAuthClient.loginWithXbox(xsts)
        val hasEntitlement = minecraftAuthClient.checkGameOwnership(mcAuth.accessToken)
        val profile = profileClient.fetchProfile(mcAuth.accessToken)
        val ownsJavaEdition = hasEntitlement || profile != null

        val expiresAt = System.currentTimeMillis() + (mcAuth.expiresInSeconds * 1000L)

        val account = if (ownsJavaEdition && profile != null) {
            logBus.info("Auth", "Verified Minecraft: Java Edition ownership for ${profile.username}.")
            MinecraftAccount(
                uuid = profile.uuid,
                username = profile.username,
                accountType = AccountType.MICROSOFT,
                accessToken = mcAuth.accessToken,
                refreshToken = msTokens.refreshToken,
                expiresAtEpochMillis = expiresAt,
                ownsJavaEdition = true,
                isMicrosoftOnlineToken = msTokens.isMicrosoftOnlineToken,
                skinUrl = profile.activeSkinUrl,
                skinVariant = profile.skinVariant,
                capes = profile.capes,
                activeCapeId = profile.activeCapeId,
                isSelected = true
            )
        } else {
            logBus.warn(
                "Auth",
                "Signed into Microsoft account without a Minecraft: Java Edition license; restricting to Demo mode."
            )
            MinecraftAccount(
                uuid = UUID.nameUUIDFromBytes("demo:${xsts.userHash}".toByteArray()).toString().replace("-", ""),
                username = "DemoPlayer",
                accountType = AccountType.DEMO,
                accessToken = mcAuth.accessToken,
                refreshToken = msTokens.refreshToken,
                expiresAtEpochMillis = expiresAt,
                ownsJavaEdition = false,
                isMicrosoftOnlineToken = msTokens.isMicrosoftOnlineToken,
                isSelected = true
            )
        }

        vault.upsert(account, select = true)
        return account
    }

    fun activateDemoAccount(): MinecraftAccount {
        val existing = vault.getAll().firstOrNull { it.accountType == AccountType.DEMO && !it.ownsJavaEdition }
        if (existing != null) {
            vault.select(existing.uuid)
            return existing
        }
        val demo = MinecraftAccount(
            uuid = "00000000000000000000000000000000",
            username = "PlayerDemo",
            accountType = AccountType.DEMO,
            accessToken = "0",
            refreshToken = "",
            expiresAtEpochMillis = Long.MAX_VALUE,
            ownsJavaEdition = false,
            isSelected = true
        )
        vault.upsert(demo, select = true)
        logBus.info("Auth", "Selected EULA-compliant Demo mode account.")
        return demo
    }

    /**
     * Resolves a launch-ready session.
     * - Verified Microsoft accounts refresh automatically when expired.
     * - Offline play is only permitted for verified Java Edition owners when offlinePlayForOwners = true.
     * - Unowned / Demo accounts always launch with --demo.
     */
    suspend fun prepareLaunchSession(
        requireOnlineMultiplayer: Boolean,
        allowOfflineForOwners: Boolean
    ): LaunchSession {
        val selected = vault.getSelected()
            ?: throw AuthFlowException("No account selected. Sign in with Microsoft or start Demo mode.")

        if (!selected.ownsJavaEdition || selected.accountType == AccountType.DEMO) {
            if (requireOnlineMultiplayer) {
                throw AuthFlowException("Online multiplayer requires a Microsoft account that owns Minecraft: Java Edition.")
            }
            return LaunchSession(account = selected, isDemoMode = true, isOfflineOwnerMode = false)
        }

        if (!selected.isTokenExpired) {
            return LaunchSession(account = selected, isDemoMode = false, isOfflineOwnerMode = false)
        }

        return try {
            logBus.info("Auth", "Refreshing Minecraft session token for ${selected.username}...")
            val refreshed = refreshMicrosoftAccount(selected)
            LaunchSession(account = refreshed, isDemoMode = false, isOfflineOwnerMode = false)
        } catch (ex: Exception) {
            if (!requireOnlineMultiplayer && allowOfflineForOwners && selected.ownsJavaEdition) {
                logBus.warn(
                    "Auth",
                    "Token refresh failed (${ex.message}); launching in offline owner mode for ${selected.username}."
                )
                LaunchSession(account = selected, isDemoMode = false, isOfflineOwnerMode = true)
            } else {
                throw AuthFlowException(
                    "Session expired and could not refresh (${ex.message}). Check your connection or sign in again.",
                    ex
                )
            }
        }
    }

    suspend fun refreshMicrosoftAccount(account: MinecraftAccount): MinecraftAccount {
        if (account.refreshToken.isBlank()) {
            throw AuthFlowException("No refresh token available. Please sign in with Microsoft again.")
        }
        val msTokens = msOAuthClient.refreshToken(
            refreshToken = account.refreshToken,
            isMicrosoftOnlineToken = account.isMicrosoftOnlineToken
        )
        return finalizeMicrosoftLogin(msTokens)
    }

    suspend fun refreshProfile(account: MinecraftAccount): MinecraftAccount {
        val valid = if (account.isTokenExpired) refreshMicrosoftAccount(account) else account
        val profile = profileClient.fetchProfile(valid.accessToken)
            ?: throw AuthFlowException("Minecraft profile unavailable for this account.")
        val updated = valid.copy(
            username = profile.username,
            skinUrl = profile.activeSkinUrl,
            skinVariant = profile.skinVariant,
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.upsert(updated, select = valid.isSelected)
        return updated
    }

    suspend fun uploadSkin(account: MinecraftAccount, variant: SkinVariant, pngBytes: ByteArray): MinecraftAccount {
        val valid = ensureLicensedMicrosoftToken(account)
        val profile = profileClient.uploadSkinPng(valid.accessToken, variant, pngBytes)
        val updated = valid.copy(
            skinUrl = profile.activeSkinUrl,
            skinVariant = profile.skinVariant,
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.upsert(updated, select = valid.isSelected)
        logBus.info("Auth", "Updated skin (${variant.apiValue}) for ${updated.username}.")
        return updated
    }

    suspend fun setSkinFromUrl(account: MinecraftAccount, variant: SkinVariant, skinUrl: String): MinecraftAccount {
        val valid = ensureLicensedMicrosoftToken(account)
        val profile = profileClient.setSkinFromUrl(valid.accessToken, variant, skinUrl)
        val updated = valid.copy(
            skinUrl = profile.activeSkinUrl,
            skinVariant = profile.skinVariant,
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.upsert(updated, select = valid.isSelected)
        return updated
    }

    suspend fun resetSkin(account: MinecraftAccount): MinecraftAccount {
        val valid = ensureLicensedMicrosoftToken(account)
        val profile = profileClient.resetSkin(valid.accessToken)
        val updated = valid.copy(
            skinUrl = profile.activeSkinUrl,
            skinVariant = profile.skinVariant,
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.upsert(updated, select = valid.isSelected)
        return updated
    }

    suspend fun setActiveCape(account: MinecraftAccount, capeId: String?): MinecraftAccount {
        val valid = ensureLicensedMicrosoftToken(account)
        val profile = profileClient.setActiveCape(valid.accessToken, capeId)
        val updated = valid.copy(
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.upsert(updated, select = valid.isSelected)
        return updated
    }

    private suspend fun ensureLicensedMicrosoftToken(account: MinecraftAccount): MinecraftAccount {
        if (!account.ownsJavaEdition || account.accountType != AccountType.MICROSOFT) {
            throw AuthFlowException("Skin and cape customization requires a verified Microsoft Java Edition account.")
        }
        return if (account.isTokenExpired) refreshMicrosoftAccount(account) else account
    }
}
