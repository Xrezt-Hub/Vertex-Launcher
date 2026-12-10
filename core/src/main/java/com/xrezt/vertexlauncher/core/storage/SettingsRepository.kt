package com.xrezt.vertexlauncher.core.storage

import android.app.ActivityManager
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xrezt.vertexlauncher.core.model.LauncherSettings
import com.xrezt.vertexlauncher.core.model.RendererBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "vertex_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val RAM_MB = intPreferencesKey("ram_mb")
        val JVM_ARGS = stringPreferencesKey("jvm_args")
        val RESOLUTION_SCALE = floatPreferencesKey("resolution_scale")
        val SHOW_FPS = booleanPreferencesKey("show_fps")
        val RENDERER = stringPreferencesKey("renderer")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ACCENT_COLOR = longPreferencesKey("accent_color")
        val GYRO_ENABLED = booleanPreferencesKey("gyro_enabled")
        val GYRO_SENSITIVITY = floatPreferencesKey("gyro_sensitivity")
        val MOUSE_SENSITIVITY = floatPreferencesKey("mouse_sensitivity")
        val ACTIVE_ACCOUNT_UUID = stringPreferencesKey("active_account_uuid")
        val SELECTED_INSTANCE_ID = stringPreferencesKey("selected_instance_id")
        val CURSEFORGE_KEY = stringPreferencesKey("curseforge_api_key")
    }

    val deviceMemoryInfoMb: Pair<Int, Int> by lazy {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalMb = (mi.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(2048)
        val safeMaxMb = ((totalMb * 0.65).toInt() / 128) * 128
        totalMb to safeMaxMb.coerceIn(1024, 8192)
    }

    val settings: Flow<LauncherSettings> = context.settingsDataStore.data.map { prefs ->
        val defaultRam = (deviceMemoryInfoMb.second / 2).coerceIn(1024, 3072)
        LauncherSettings(
            ramAllocationMb = prefs[Keys.RAM_MB] ?: defaultRam,
            jvmArguments = prefs[Keys.JVM_ARGS] ?: LauncherSettings().jvmArguments,
            resolutionScale = prefs[Keys.RESOLUTION_SCALE] ?: 0.85f,
            showFpsOverlay = prefs[Keys.SHOW_FPS] ?: true,
            rendererBackend = prefs[Keys.RENDERER]?.let { RendererBackend.fromId(it) }
                ?: RendererBackend.MOBILE_GLUES,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            accentColorHex = prefs[Keys.ACCENT_COLOR] ?: 0xFF38BDF8,
            gyroAimEnabled = prefs[Keys.GYRO_ENABLED] ?: false,
            gyroSensitivity = prefs[Keys.GYRO_SENSITIVITY] ?: 1.0f,
            mouseSensitivity = prefs[Keys.MOUSE_SENSITIVITY] ?: 1.0f,
            activeAccountUuid = prefs[Keys.ACTIVE_ACCOUNT_UUID],
            selectedInstanceId = prefs[Keys.SELECTED_INSTANCE_ID],
            curseForgeApiKey = prefs[Keys.CURSEFORGE_KEY] ?: ""
        )
    }

    suspend fun current(): LauncherSettings = settings.first()

    suspend fun update(transform: (LauncherSettings) -> LauncherSettings) {
        val updated = transform(current())
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RAM_MB] = updated.ramAllocationMb.coerceIn(512, deviceMemoryInfoMb.second)
            prefs[Keys.JVM_ARGS] = updated.jvmArguments
            prefs[Keys.RESOLUTION_SCALE] = updated.resolutionScale.coerceIn(0.4f, 1.0f)
            prefs[Keys.SHOW_FPS] = updated.showFpsOverlay
            prefs[Keys.RENDERER] = updated.rendererBackend.id
            prefs[Keys.DARK_THEME] = updated.darkTheme
            prefs[Keys.ACCENT_COLOR] = updated.accentColorHex
            prefs[Keys.GYRO_ENABLED] = updated.gyroAimEnabled
            prefs[Keys.GYRO_SENSITIVITY] = updated.gyroSensitivity.coerceIn(0.2f, 3.0f)
            prefs[Keys.MOUSE_SENSITIVITY] = updated.mouseSensitivity.coerceIn(0.2f, 3.0f)
            if (updated.activeAccountUuid != null) {
                prefs[Keys.ACTIVE_ACCOUNT_UUID] = updated.activeAccountUuid
            } else {
                prefs.remove(Keys.ACTIVE_ACCOUNT_UUID)
            }
            if (updated.selectedInstanceId != null) {
                prefs[Keys.SELECTED_INSTANCE_ID] = updated.selectedInstanceId
            } else {
                prefs.remove(Keys.SELECTED_INSTANCE_ID)
            }
            prefs[Keys.CURSEFORGE_KEY] = updated.curseForgeApiKey
        }
    }
}
