package com.xrezt.vertexlauncher.auth.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.MinecraftAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EncryptedAccountVault @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
    private val logBus: LogBus
) {
    private val prefsFileName = "vertex_secure_accounts"
    private val accountsKey = "accounts_json_v1"
    private val lock = Any()

    private val encryptedPrefs: SharedPreferences by lazy { createEncryptedPrefs() }

    private val _accounts = MutableStateFlow<List<MinecraftAccount>>(emptyList())
    val accounts: StateFlow<List<MinecraftAccount>> = _accounts.asStateFlow()

    init {
        _accounts.value = loadFromPrefs()
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        return try {
            buildEncryptedPrefs()
        } catch (ex: Exception) {
            logBus.warn("AuthVault", "Keystore encryption key invalidated (${ex.message}); resetting secure vault.")
            context.deleteSharedPreferences(prefsFileName)
            buildEncryptedPrefs()
        }
    }

    private fun buildEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            prefsFileName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun loadFromPrefs(): List<MinecraftAccount> {
        return try {
            val raw = encryptedPrefs.getString(accountsKey, null) ?: return emptyList()
            json.decodeFromString<List<MinecraftAccount>>(raw)
        } catch (ex: Exception) {
            logBus.error("AuthVault", "Failed to decode stored accounts: ${ex.message}")
            emptyList()
        }
    }

    private fun saveToPrefs(list: List<MinecraftAccount>) {
        val serialized = json.encodeToString(list)
        encryptedPrefs.edit().putString(accountsKey, serialized).apply()
        _accounts.value = list
    }

    fun getAll(): List<MinecraftAccount> = synchronized(lock) { _accounts.value }

    fun getSelected(): MinecraftAccount? = synchronized(lock) {
        _accounts.value.firstOrNull { it.isSelected } ?: _accounts.value.firstOrNull()
    }

    fun upsert(account: MinecraftAccount, select: Boolean = true) {
        synchronized(lock) {
            val existing = _accounts.value.filterNot { it.uuid.equals(account.uuid, ignoreCase = true) }
            val normalized = if (select) {
                existing.map { it.copy(isSelected = false) } + account.copy(isSelected = true)
            } else {
                val hasSelected = existing.any { it.isSelected }
                existing + account.copy(isSelected = !hasSelected)
            }
            saveToPrefs(normalized)
        }
    }

    fun select(uuid: String) {
        synchronized(lock) {
            val updated = _accounts.value.map {
                it.copy(isSelected = it.uuid.equals(uuid, ignoreCase = true))
            }
            saveToPrefs(updated)
        }
    }

    fun remove(uuid: String) {
        synchronized(lock) {
            val remaining = _accounts.value.filterNot { it.uuid.equals(uuid, ignoreCase = true) }
            val adjusted = if (remaining.isNotEmpty() && remaining.none { it.isSelected }) {
                remaining.mapIndexed { idx, acc -> acc.copy(isSelected = idx == 0) }
            } else {
                remaining
            }
            saveToPrefs(adjusted)
        }
    }
}
