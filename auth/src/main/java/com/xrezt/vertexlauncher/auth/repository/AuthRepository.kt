package com.xrezt.vertexlauncher.auth.repository

import com.xrezt.vertexlauncher.auth.network.DeviceCodeResponse
import com.xrezt.vertexlauncher.auth.network.MicrosoftOAuthClient
import com.xrezt.vertexlauncher.auth.network.MinecraftAuthClient
import com.xrezt.vertexlauncher.auth.network.XboxLiveClient
import com.xrezt.vertexlauncher.auth.storage.EncryptedAccountVault
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.AccountType
import com.xrezt.vertexlauncher.core.model.MinecraftAccount
import com.xrezt.vertexlauncher.core.storage.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DeviceLoginState {
    data object Idle : DeviceLoginState
    data class WaitingForUser(val userCode: String, val verificationUri: String) : DeviceLoginState
    data class ExchangingTokens(val step: String) : DeviceLoginState
    data class Success(val account: MinecraftAccount) : DeviceLoginState
    data class Error(val message: String) : DeviceLoginState
}

@Singleton
class AuthRepository @Inject constructor(
    private val vault: EncryptedAccountVault,
    private val msClient: MicrosoftOAuthClient,
    private val xblClient: XboxLiveClient,
    private val mcClient: MinecraftAuthClient,
    private val settingsRepository: SettingsRepository,
    private val logBus: LogBus
) {
    private val _accounts = MutableStateFlow<List<MinecraftAccount>>(vault.loadAccounts())
    val accounts: StateFlow<List<MinecraftAccount>> = _accounts.asStateFlow()

    private val _loginState = MutableStateFlow<DeviceLoginState>(DeviceLoginState.Idle)
    val loginState: StateFlow<DeviceLoginState> = _loginState.asStateFlow()

    suspend fun getActiveAccount(): MinecraftAccount? {
        val activeUuid = settingsRepository.current().activeAccountUuid
        val list = _accounts.value
        return list.firstOrNull { it.uuid == activeUuid } ?: list.firstOrNull()
    }

    suspend fun selectAccount(uuid: String) {
        settingsRepository.update { it.copy(activeAccountUuid = uuid) }
    }

    suspend fun removeAccount(uuid: String) {
        val updated = _accounts.value.filterNot { it.uuid == uuid }
        persist(updated)
        if (settingsRepository.current().activeAccountUuid == uuid) {
            settingsRepository.update { it.copy(activeAccountUuid = updated.firstOrNull()?.uuid) }
        }
    }

    fun resetLoginState() {
        _loginState.value = DeviceLoginState.Idle
    }

    suspend fun startAndCompleteMicrosoftDeviceLogin(): Result<MinecraftAccount> = runCatching {
        logBus.info("Auth", "Requesting Microsoft OAuth device code...")
        val deviceCode: DeviceCodeResponse = msClient.requestDeviceCode()
        _loginState.value = DeviceLoginState.WaitingForUser(
            userCode = deviceCode.userCode,
            verificationUri = deviceCode.verificationUri
        )

        val deadline = System.currentTimeMillis() + (deviceCode.expiresIn * 1000L)
        var intervalMs = (deviceCode.interval.coerceAtLeast(3)) * 1000L

        var msAccessToken = ""
        var msRefreshToken = ""

        while (System.currentTimeMillis() < deadline) {
            delay(intervalMs)
            val tokenResp = msClient.pollDeviceCodeToken(deviceCode.deviceCode)
            when (tokenResp.error) {
                null -> {
                    msAccessToken = tokenResp.accessToken
                    msRefreshToken = tokenResp.refreshToken
                    break
                }
                "authorization_pending" -> continue
                "slow_down" -> {
                    intervalMs += 2000L
                    continue
                }
                else -> throw IllegalStateException(tokenResp.errorDescription ?: tokenResp.error)
            }
        }

        if (msAccessToken.isBlank()) {
            throw IllegalStateException("Microsoft sign-in timed out. Please try again.")
        }

        val account = exchangeMicrosoftTokenForAccount(msAccessToken, msRefreshToken)
        upsertAndSelect(account)
        _loginState.value = DeviceLoginState.Success(account)
        account
    }.onFailure { err ->
        logBus.error("Auth", "Microsoft login failed: ${err.message}")
        _loginState.value = DeviceLoginState.Error(err.message ?: "Authentication failed")
    }

    suspend fun ensureFreshAccount(account: MinecraftAccount): Result<MinecraftAccount> = runCatching {
        if (account.accountType == AccountType.DEMO || !account.isTokenExpired) {
            return@runCatching account
        }
        logBus.info("Auth", "Refreshing Microsoft session for ${account.username}...")
        val refreshedMs = msClient.refreshAccessToken(account.refreshToken)
        val refreshed = exchangeMicrosoftTokenForAccount(
            msAccessToken = refreshedMs.accessToken,
            msRefreshToken = refreshedMs.refreshToken.ifBlank { account.refreshToken }
        )
        upsertAndSelect(refreshed)
        refreshed
    }

    suspend fun createDemoAccount(): MinecraftAccount {
        val demo = MinecraftAccount(
            uuid = "00000000000030008000000000000001",
            username = "DemoPlayer",
            accountType = AccountType.DEMO,
            accessToken = "0",
            refreshToken = "",
            ownsMinecraft = false
        )
        upsertAndSelect(demo)
        logBus.info("Auth", "Added official Demo mode profile (singleplayer demo only).")
        return demo
    }

    suspend fun uploadSkin(account: MinecraftAccount, skinFile: File, slim: Boolean): Result<MinecraftAccount> =
        runCatching {
            val fresh = ensureFreshAccount(account).getOrThrow()
            require(fresh.accountType == AccountType.MICROSOFT) { "Skin upload requires a Microsoft account." }
            val profile = mcClient.uploadSkinFile(fresh.accessToken, skinFile, if (slim) "slim" else "classic")
            val activeSkin = profile.skins.firstOrNull { it.state.equals("ACTIVE", true) }
            val updated = fresh.copy(
                skinUrl = activeSkin?.url ?: fresh.skinUrl,
                skinVariant = activeSkin?.variant ?: fresh.skinVariant,
                capes = profile.capes
            )
            upsertAndSelect(updated)
            updated
        }

    suspend fun setActiveCape(account: MinecraftAccount, capeId: String?): Result<MinecraftAccount> =
        runCatching {
            val fresh = ensureFreshAccount(account).getOrThrow()
            require(fresh.accountType == AccountType.MICROSOFT) { "Cape management requires a Microsoft account." }
            val profile = mcClient.setActiveCape(fresh.accessToken, capeId)
            val updated = fresh.copy(
                capes = profile.capes,
                activeCapeId = profile.capes.firstOrNull { it.state.equals("ACTIVE", true) }?.id
            )
            upsertAndSelect(updated)
            updated
        }

    private suspend fun exchangeMicrosoftTokenForAccount(
        msAccessToken: String,
        msRefreshToken: String
    ): MinecraftAccount {
        _loginState.value = DeviceLoginState.ExchangingTokens("Authenticating with Xbox Live & XSTS...")
        val xsts = xblClient.authenticate(msAccessToken)

        _loginState.value = DeviceLoginState.ExchangingTokens("Signing into Minecraft Services...")
        val mcToken = mcClient.loginWithXbox(xsts)

        _loginState.value = DeviceLoginState.ExchangingTokens("Verifying Minecraft: Java Edition ownership...")
        val owns = mcClient.verifyGameOwnership(mcToken.accessToken)
        if (!owns) {
            throw IllegalStateException("This Microsoft account does not own Minecraft: Java Edition. Purchase it on minecraft.net or use Demo mode.")
        }

        _loginState.value = DeviceLoginState.ExchangingTokens("Loading player profile & skin...")
        val profile = mcClient.fetchProfile(mcToken.accessToken)
        val activeSkin = profile.skins.firstOrNull { it.state.equals("ACTIVE", true) }
        val activeCape = profile.capes.firstOrNull { it.state.equals("ACTIVE", true) }

        logBus.info("Auth", "Signed in as ${profile.name} (${profile.id})")
        return MinecraftAccount(
            uuid = profile.id,
            username = profile.name,
            accountType = AccountType.MICROSOFT,
            accessToken = mcToken.accessToken,
            refreshToken = msRefreshToken,
            xuid = xsts.userHash,
            tokenExpiresAtEpochMs = System.currentTimeMillis() + (mcToken.expiresIn * 1000L),
            ownsMinecraft = true,
            skinUrl = activeSkin?.url,
            skinVariant = activeSkin?.variant ?: "CLASSIC",
            capes = profile.capes,
            activeCapeId = activeCape?.id,
            lastRefreshedEpochMs = System.currentTimeMillis()
        )
    }

    private suspend fun upsertAndSelect(account: MinecraftAccount) {
        val list = _accounts.value.filterNot { it.uuid == account.uuid } + account
        persist(list)
        settingsRepository.update { it.copy(activeAccountUuid = account.uuid) }
    }

    private fun persist(list: List<MinecraftAccount>) {
        vault.saveAccounts(list)
        _accounts.value = list
    }
}
