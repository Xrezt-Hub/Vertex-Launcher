package com.xrezt.vertexlauncher.auth.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.Account
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class StoredAccountRecord(
    val account: Account,
    val microsoftRefreshToken: String? = null,
    val microsoftAccessToken: String? = null,
    val minecraftAccessToken: String? = null
)

@Singleton
class EncryptedAccountVault @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
    private val logBus: LogBus
) {
    private val prefsName = "vertex_secure_accounts_v1"
    private val keyRecords = "account_records_json"
    private val keyActiveAccountId = "active_account_id"
    private val lock = Any()

    private val prefs: SharedPreferences by lazy { createEncryptedPrefs() }

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    init {
        refreshStateLocked()
    }

    fun getAllRecords(): List<StoredAccountRecord> = synchronized(lock) {
        val raw = prefs.getString(keyRecords, null) ?: return emptyList()
        runCatching { json.decodeFromString<List<StoredAccountRecord>>(raw) }
            .onFailure { logBus.error("AuthVault", "Failed to decode vault records: ${it.message}") }
            .getOrDefault(emptyList())
    }

    fun getRecord(accountId: String): StoredAccountRecord? =
        getAllRecords().firstOrNull { it.account.id == accountId }

    fun getActiveRecord(): StoredAccountRecord? = synchronized(lock) {
        val activeId = prefs.getString(keyActiveAccountId, null)
        val records = getAllRecords()
        records.firstOrNull { it.account.id == activeId } ?: records.firstOrNull()
    }

    fun saveRecord(record: StoredAccountRecord, setActive: Boolean = true) = synchronized(lock) {
        val existing = getAllRecords().filterNot { it.account.id == record.account.id }
        val updated = existing + record
        val activeId = if (setActive) record.account.id else (prefs.getString(keyActiveAccountId, null) ?: record.account.id)
        persistLocked(updated, activeId)
    }

    fun setActiveAccount(accountId: String) = synchronized(lock) {
        val records = getAllRecords()
        if (records.any { it.account.id == accountId }) {
            persistLocked(records, accountId)
        }
    }

    fun removeAccount(accountId: String) = synchronized(lock) {
        val remaining = getAllRecords().filterNot { it.account.id == accountId }
        val currentActive = prefs.getString(keyActiveAccountId, null)
        val nextActive = if (currentActive == accountId) remaining.firstOrNull()?.account?.id else currentActive
        persistLocked(remaining, nextActive)
    }

    private fun persistLocked(records: List<StoredAccountRecord>, activeId: String?) {
        val normalized = records.map { rec ->
            rec.copy(account = rec.account.copy(isActive = rec.account.id == activeId))
        }
        prefs.edit()
            .putString(keyRecords, json.encodeToString(normalized))
            .putString(keyActiveAccountId, activeId)
            .apply()
        _accounts.value = normalized.map { it.account }
    }

    private fun refreshStateLocked() = synchronized(lock) {
        val activeId = prefs.getString(keyActiveAccountId, null)
        val records = getAllRecords()
        _accounts.value = records.map { rec ->
            rec.account.copy(isActive = rec.account.id == activeId || (activeId == null && rec == records.firstOrNull()))
        }
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        return try {
            buildEncryptedPrefs()
        } catch (ex: Exception) {
            logBus.warn("AuthVault", "Keystore error (${ex.javaClass.simpleName}); resetting encrypted account vault.")
            context.deleteSharedPreferences(prefsName)
            buildEncryptedPrefs()
        }
    }

    private fun buildEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            prefsName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
}
