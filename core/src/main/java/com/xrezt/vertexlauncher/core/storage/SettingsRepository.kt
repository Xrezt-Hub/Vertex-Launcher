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
        val RAM_MB = intPreferencesKey("ram_allocation_mb")
        val RENDERER = stringPreferencesKey("default_renderer")
        val JVM_ARGS = stringPreferencesKey("custom_jvm_args")
        val RES_SCALE = intPreferencesKey("resolution_scale_percent")
        val SHOW_FPS = booleanPreferencesKey("show_fps_overlay")
        val ACCENT_COLOR = longPreferencesKey("accent_color_argb")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val GYRO_ENABLED = booleanPreferencesKey("gyro_aim_enabled")
        val GYRO_SENS = floatPreferencesKey("gyro_sensitivity")
        val MOUSE_SENS = floatPreferencesKey("mouse_sensitivity")
        val TOUCH_OPACITY = floatPreferencesKey("touch_control_opacity")
        val SELECTED_INSTANCE = stringPreferencesKey("selected_instance_id")
        val CF_API_KEY = stringPreferencesKey("curseforge_api_key")
        val OFFLINE_OWNERS = booleanPreferencesKey("offline_play_for_owners")
        val SUSTAINED_PERF = booleanPreferencesKey("sustained_performance")
    }

    val deviceTotalRamMb: Int by lazy {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        (memInfo.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(1024)
    }

    val safeMaxRamMb: Int
        get() = ((deviceTotalRamMb * 0.65f).toInt() / 128 * 128).coerceIn(768, 8192)

    val recommendedRamMb: Int
        get() = ((deviceTotalRamMb * 0.35f).toInt() / 128 * 128).coerceIn(1024, safeMaxRamMb)

    val settingsFlow: Flow<LauncherSettings> = context.settingsDataStore.data.map { prefs ->
        val default = LauncherSettings(ramAllocationMb = recommendedRamMb)
        LauncherSettings(
            ramAllocationMb = (prefs[Keys.RAM_MB] ?: default.ramAllocationMb).coerceIn(512, safeMaxRamMb),
            defaultRenderer = RendererBackend.fromId(prefs[Keys.RENDERER]),
            customJvmArgs = prefs[Keys.JVM_ARGS] ?: default.customJvmArgs,
            resolutionScalePercent = (prefs[Keys.RES_SCALE] ?: default.resolutionScalePercent).coerceIn(50, 100),
            showFpsOverlay = prefs[Keys.SHOW_FPS] ?: default.showFpsOverlay,
            accentColorArgb = prefs[Keys.ACCENT_COLOR] ?: default.accentColorArgb,
            darkTheme = prefs[Keys.DARK_THEME] ?: default.darkTheme,
            gyroAimEnabled = prefs[Keys.GYRO_ENABLED] ?: default.gyroAimEnabled,
            gyroSensitivity = (prefs[Keys.GYRO_SENS] ?: default.gyroSensitivity).coerceIn(0.2f, 3.0f),
            mouseSensitivity = (prefs[Keys.MOUSE_SENS] ?: default.mouseSensitivity).coerceIn(0.2f, 3.0f),
            touchControlOpacity = (prefs[Keys.TOUCH_OPACITY] ?: default.touchControlOpacity).coerceIn(0.2f, 1.0f),
            selectedInstanceId = prefs[Keys.SELECTED_INSTANCE],
            curseForgeApiKey = prefs[Keys.CF_API_KEY] ?: "",
            offlinePlayForOwners = prefs[Keys.OFFLINE_OWNERS] ?: false,
            enableSustainedPerformance = prefs[Keys.SUSTAINED_PERF] ?: true
        )
    }

    suspend fun getSettings(): LauncherSettings = settingsFlow.first()

    suspend fun updateSettings(transform: (LauncherSettings) -> LauncherSettings) {
        val updated = transform(getSettings())
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RAM_MB] = updated.ramAllocationMb.coerceIn(512, safeMaxRamMb)
            prefs[Keys.RENDERER] = updated.defaultRenderer.id
            prefs[Keys.JVM_ARGS] = updated.customJvmArgs
            prefs[Keys.RES_SCALE] = updated.resolutionScalePercent.coerceIn(50, 100)
            prefs[Keys.SHOW_FPS] = updated.showFpsOverlay
            prefs[Keys.ACCENT_COLOR] = updated.accentColorArgb
            prefs[Keys.DARK_THEME] = updated.darkTheme
            prefs[Keys.GYRO_ENABLED] = updated.gyroAimEnabled
            prefs[Keys.GYRO_SENS] = updated.gyroSensitivity
            prefs[Keys.MOUSE_SENS] = updated.mouseSensitivity
            prefs[Keys.TOUCH_OPACITY] = updated.touchControlOpacity
            if (updated.selectedInstanceId != null) {
                prefs[Keys.SELECTED_INSTANCE] = updated.selectedInstanceId
            } else {
                prefs.remove(Keys.SELECTED_INSTANCE)
            }
            prefs[Keys.CF_API_KEY] = updated.curseForgeApiKey
            prefs[Keys.OFFLINE_OWNERS] = updated.offlinePlayForOwners
            prefs[Keys.SUSTAINED_PERF] = updated.enableSustainedPerformance
        }
    }
}
