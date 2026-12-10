package com.xrezt.vertexlauncher.auth.repository

import com.xrezt.vertexlauncher.auth.network.DeviceCodeResponse
import com.xrezt.vertexlauncher.auth.network.MicrosoftAuthException
import com.xrezt.vertexlauncher.auth.network.MicrosoftOAuthClient
import com.xrezt.vertexlauncher.auth.network.MicrosoftTokenResponse
import com.xrezt.vertexlauncher.auth.network.MinecraftAuthClient
import com.xrezt.vertexlauncher.auth.network.MinecraftProfileClient
import com.xrezt.vertexlauncher.auth.network.PkceSession
import com.xrezt.vertexlauncher.auth.network.XboxLiveClient
import com.xrezt.vertexlauncher.auth.storage.EncryptedAccountVault
import com.xrezt.vertexlauncher.auth.storage.StoredAccountRecord
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.Account
import com.xrezt.vertexlauncher.core.model.AccountType
import com.xrezt.vertexlauncher.core.model.SkinVariant
import com.xrezt.vertexlauncher.core.storage.SettingsRepository
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class LaunchCredentials(
    val username: String,
    val uuid: String,
    val accessToken: String,
    val userType: String,
    val isDemo: Boolean
)

@Singleton
class AuthRepository @Inject constructor(
    private val oauthClient: MicrosoftOAuthClient,
    private val xboxClient: XboxLiveClient,
    private val mcAuthClient: MinecraftAuthClient,
    private val profileClient: MinecraftProfileClient,
    private val vault: EncryptedAccountVault,
    private val settingsRepository: SettingsRepository,
    private val logBus: LogBus
) {
    val accounts: StateFlow<List<Account>> = vault.accounts

    @Volatile
    private var pendingPkceSession: PkceSession? = null

    fun activeAccount(): Account? = vault.getActiveRecord()?.account

    fun setActiveAccount(accountId: String) {
        vault.setActiveAccount(accountId)
    }

    fun removeAccount(accountId: String) {
        vault.removeAccount(accountId)
    }

    fun ensureDemoAccount(): Account {
        val existing = vault.getRecord("demo-account")?.account
        if (existing != null) {
            vault.setActiveAccount(existing.id)
            return existing
        }
        val demo = Account.demoAccount().copy(isActive = true)
        vault.saveRecord(StoredAccountRecord(account = demo), setActive = true)
        return demo
    }

    suspend fun beginDeviceCodeLogin(): DeviceCodeResponse {
        val clientId = settingsRepository.current().microsoftClientId
        logBus.info("Auth", "Requesting Microsoft OAuth device code...")
        return oauthClient.requestDeviceCode(clientId)
    }

    suspend fun completeDeviceCodeLogin(deviceCode: DeviceCodeResponse): Account {
        val clientId = settingsRepository.current().microsoftClientId
        val msTokens = oauthClient.pollDeviceCodeToken(clientId, deviceCode)
        return finishMicrosoftChain(msTokens)
    }

    suspend fun startBrowserPkceLogin(): PkceSession {
        val clientId = settingsRepository.current().microsoftClientId
        val session = oauthClient.createBrowserPkceSession(clientId)
        pendingPkceSession = session
        return session
    }

    suspend fun completeBrowserPkceCallback(code: String, state: String?): Account {
        val session = pendingPkceSession
            ?: throw MicrosoftAuthException("No active browser sign-in session found.")
        if (state != null && state != session.state) {
            throw MicrosoftAuthException("OAuth state mismatch. Please retry sign-in.")
        }
        pendingPkceSession = null
        val clientId = settingsRepository.current().microsoftClientId
        val msTokens = oauthClient.exchangeAuthorizationCode(clientId, code, session.codeVerifier)
        return finishMicrosoftChain(msTokens)
    }

    suspend fun ensureFreshLaunchCredentials(
        accountId: String?,
        requireOnlineMultiplayer: Boolean
    ): LaunchCredentials {
        val record = accountId?.let { vault.getRecord(it) } ?: vault.getActiveRecord()
        if (record == null) {
            if (requireOnlineMultiplayer) {
                throw MicrosoftAuthException("Sign in with a Microsoft account that owns Minecraft: Java Edition to join online servers.")
            }
            val demo = ensureDemoAccount()
            return LaunchCredentials(
                username = demo.username,
                uuid = demo.uuid,
                accessToken = "0",
                userType = "msa",
                isDemo = true
            )
        }

        if (record.account.type == AccountType.DEMO) {
            if (requireOnlineMultiplayer) {
                throw MicrosoftAuthException("Demo accounts cannot join online-mode servers. Sign in with Microsoft.")
            }
            return LaunchCredentials(
                username = record.account.username,
                uuid = record.account.uuid,
                accessToken = "0",
                userType = "msa",
                isDemo = true
            )
        }

        val currentRecord = if (record.account.isTokenExpired || record.minecraftAccessToken.isNullOrBlank()) {
            try {
                refreshMicrosoftAccount(record)
            } catch (ioEx: IOException) {
                if (requireOnlineMultiplayer) {
                    throw MicrosoftAuthException("Network unavailable to refresh Microsoft session token for multiplayer.", ioEx)
                }
                if (!record.account.ownsMinecraft) {
                    throw MicrosoftAuthException("Ownership could not be verified offline. Connect to the internet to sign in.", ioEx)
                }
                logBus.warn("Auth", "Offline launch using verified account ${record.account.username}.")
                record
            }
        } else {
            record
        }

        val ownsGame = currentRecord.account.ownsMinecraft
        if (requireOnlineMultiplayer && !ownsGame) {
            throw MicrosoftAuthException("This Microsoft account does not own Minecraft: Java Edition. Online multiplayer requires ownership.")
        }

        return LaunchCredentials(
            username = currentRecord.account.username,
            uuid = currentRecord.account.uuid,
            accessToken = currentRecord.minecraftAccessToken.orEmpty().ifBlank { "0" },
            userType = "msa",
            isDemo = !ownsGame
        )
    }

    suspend fun refreshActiveProfile(): Account {
        val record = vault.getActiveRecord()
            ?: throw MicrosoftAuthException("No active account selected.")
        if (record.account.type != AccountType.MICROSOFT) return record.account
        val fresh = if (record.account.isTokenExpired || record.minecraftAccessToken.isNullOrBlank()) {
            refreshMicrosoftAccount(record)
        } else {
            record
        }
        val token = fresh.minecraftAccessToken
            ?: throw MicrosoftAuthException("Missing Minecraft session token.")
        val profile = profileClient.fetchProfile(token)
            ?: throw MicrosoftAuthException("No Minecraft: Java Edition profile found on this account.")
        val updatedAccount = fresh.account.copy(
            username = profile.username,
            uuid = profile.uuid,
            skinUrl = profile.skinUrl,
            skinVariant = profile.skinVariant,
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.saveRecord(fresh.copy(account = updatedAccount), setActive = true)
        return updatedAccount
    }

    suspend fun uploadSkin(pngBytes: ByteArray, variant: SkinVariant): Account {
        val record = requireFreshMicrosoftRecord()
        val profile = profileClient.uploadSkin(record.minecraftAccessToken!!, pngBytes, variant)
        val updated = record.account.copy(
            skinUrl = profile.skinUrl,
            skinVariant = profile.skinVariant,
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.saveRecord(record.copy(account = updated), setActive = true)
        return updated
    }

    suspend fun resetSkin(): Account {
        val record = requireFreshMicrosoftRecord()
        val profile = profileClient.resetSkin(record.minecraftAccessToken!!)
            ?: return record.account
        val updated = record.account.copy(
            skinUrl = profile.skinUrl,
            skinVariant = profile.skinVariant
        )
        vault.saveRecord(record.copy(account = updated), setActive = true)
        return updated
    }

    suspend fun setActiveCape(capeId: String?): Account {
        val record = requireFreshMicrosoftRecord()
        val profile = if (capeId == null) {
            profileClient.hideCape(record.minecraftAccessToken!!)
        } else {
            profileClient.setActiveCape(record.minecraftAccessToken!!, capeId)
        } ?: return record.account
        val updated = record.account.copy(
            capes = profile.capes,
            activeCapeId = profile.activeCapeId
        )
        vault.saveRecord(record.copy(account = updated), setActive = true)
        return updated
    }

    private suspend fun requireFreshMicrosoftRecord(): StoredAccountRecord {
        val record = vault.getActiveRecord()
            ?: throw MicrosoftAuthException("Sign in with Microsoft first.")
        if (record.account.type != AccountType.MICROSOFT) {
            throw MicrosoftAuthException("Skin and cape changes require a Microsoft account.")
        }
        return if (record.account.isTokenExpired || record.minecraftAccessToken.isNullOrBlank()) {
            refreshMicrosoftAccount(record)
        } else {
            record
        }
    }

    private suspend fun refreshMicrosoftAccount(record: StoredAccountRecord): StoredAccountRecord {
        val refreshToken = record.microsoftRefreshToken
            ?: throw MicrosoftAuthException("Session expired and no refresh token is available. Please sign in again.")
        val clientId = settingsRepository.current().microsoftClientId
        logBus.info("Auth", "Refreshing Microsoft session for ${record.account.username}...")
        val msTokens = oauthClient.refreshAccessToken(clientId, refreshToken)
        val updatedAccount = finishMicrosoftChain(
            msTokens = msTokens,
            fallbackRefreshToken = refreshToken
        )
        return vault.getRecord(updatedAccount.id)
            ?: throw MicrosoftAuthException("Failed to read refreshed account record.")
    }

    private suspend fun finishMicrosoftChain(
        msTokens: MicrosoftTokenResponse,
        fallbackRefreshToken: String? = null
    ): Account {
        logBus.info("Auth", "Authenticating with Xbox Live...")
        val xbl = xboxClient.authenticateXboxLive(msTokens.accessToken)
        logBus.info("Auth", "Authorizing XSTS token for Minecraft Services...")
        val xsts = xboxClient.authorizeXsts(xbl.token)
        logBus.info("Auth", "Exchanging XSTS token for Minecraft access token...")
        val mcSession = mcAuthClient.loginWithXbox(xsts.userHash, xsts.token)
        val ownsEntitled = mcAuthClient.verifyGameOwnership(mcSession.accessToken)
        val profile = profileClient.fetchProfile(mcSession.accessToken)
        val ownsMinecraft = ownsEntitled || profile != null

        val account = Account(
            id = profile?.uuid ?: "msa-${xsts.userHash}",
            username = profile?.username ?: "DemoPlayer",
            uuid = profile?.uuid ?: "00000000000000000000000000000000",
            type = AccountType.MICROSOFT,
            ownsMinecraft = ownsMinecraft,
            skinUrl = profile?.skinUrl,
            skinVariant = profile?.skinVariant ?: SkinVariant.CLASSIC,
            capes = profile?.capes ?: emptyList(),
            activeCapeId = profile?.activeCapeId,
            accessTokenExpiresAtEpochMs = System.currentTimeMillis() + (mcSession.expiresInSeconds * 1000L),
            isActive = true
        )

        vault.saveRecord(
            StoredAccountRecord(
                account = account,
                microsoftRefreshToken = msTokens.refreshToken ?: fallbackRefreshToken,
                microsoftAccessToken = msTokens.accessToken,
                minecraftAccessToken = mcSession.accessToken
            ),
            setActive = true
        )
        logBus.info("Auth", "Signed in as ${account.username} (ownsMinecraft=$ownsMinecraft)")
        return account
    }
}
