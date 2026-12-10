package com.xrezt.vertexlauncher.auth.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.MinecraftAccount
import dagger.hilt.android.qualifiers.ApplicationContext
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
    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "vertex_accounts_vault",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse { error ->
            logBus.warn("AuthVault", "Android Keystore unavailable (${error.message}); using app-private vault.")
            context.getSharedPreferences("vertex_accounts_vault_fallback", Context.MODE_PRIVATE)
        }
    }

    fun loadAccounts(): List<MinecraftAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<MinecraftAccount>>(raw) }.getOrElse {
            logBus.error("AuthVault", "Failed to parse stored accounts: ${it.message}")
            emptyList()
        }
    }

    fun saveAccounts(accounts: List<MinecraftAccount>) {
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(accounts)).apply()
    }

    companion object {
        private const val KEY_ACCOUNTS = "accounts_json"
    }
}
