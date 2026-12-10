package com.xrezt.vertexlauncher.core.storage

import android.app.ActivityManager
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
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

private val Context.vertexSettingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "vertex_launcher_settings"
)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val RAM_MB = intPreferencesKey("ram_allocation_mb")
        val RENDERER = stringPreferencesKey("renderer_backend")
        val RESOLUTION_SCALE = floatPreferencesKey("resolution_scale")
        val CUSTOM_JVM_ARGS = stringPreferencesKey("custom_jvm_args")
        val SHOW_FPS_OVERLAY = booleanPreferencesKey("show_fps_overlay")
        val SHOW_MEM_OVERLAY = booleanPreferencesKey("show_mem_overlay")
        val ACCENT_COLOR = stringPreferencesKey("accent_color_hex")
        val GYRO_ENABLED = booleanPreferencesKey("gyro_enabled")
        val GYRO_SENSITIVITY = floatPreferencesKey("gyro_sensitivity")
        val MOUSE_SENSITIVITY = floatPreferencesKey("mouse_sensitivity")
        val TOUCH_OPACITY = floatPreferencesKey("touch_opacity")
        val FULLSCREEN = booleanPreferencesKey("sustain_fullscreen")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val VERIFY_SHA1 = booleanPreferencesKey("verify_sha1")
        val CURSEFORGE_KEY = stringPreferencesKey("curseforge_api_key")
        val MS_CLIENT_ID = stringPreferencesKey("ms_client_id")
        val SELECTED_INSTANCE = stringPreferencesKey("selected_instance_id")
    }

    val settingsFlow: Flow<LauncherSettings> = context.vertexSettingsStore.data.map { prefs ->
        val defaultRam = recommendedDefaultRamMb()
        LauncherSettings(
            ramAllocationMb = prefs[Keys.RAM_MB] ?: defaultRam,
            rendererBackend = prefs[Keys.RENDERER]?.let(RendererBackend::fromId) ?: RendererBackend.GL4ES,
            resolutionScale = prefs[Keys.RESOLUTION_SCALE] ?: 0.85f,
            customJvmArgs = prefs[Keys.CUSTOM_JVM_ARGS]
                ?: "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200",
            showFpsOverlay = prefs[Keys.SHOW_FPS_OVERLAY] ?: true,
            showMemoryOverlay = prefs[Keys.SHOW_MEM_OVERLAY] ?: false,
            accentColorHex = prefs[Keys.ACCENT_COLOR] ?: "#38BDF8",
            gyroAimEnabled = prefs[Keys.GYRO_ENABLED] ?: false,
            gyroSensitivity = prefs[Keys.GYRO_SENSITIVITY] ?: 1.0f,
            mouseSensitivity = prefs[Keys.MOUSE_SENSITIVITY] ?: 1.0f,
            touchControlOpacity = prefs[Keys.TOUCH_OPACITY] ?: 0.72f,
            sustainFullscreen = prefs[Keys.FULLSCREEN] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            verifySha1OnLaunch = prefs[Keys.VERIFY_SHA1] ?: true,
            curseForgeApiKey = prefs[Keys.CURSEFORGE_KEY] ?: "",
            microsoftClientId = prefs[Keys.MS_CLIENT_ID]?.takeIf { it.isNotBlank() }
                ?: LauncherSettings.DEFAULT_MS_CLIENT_ID,
            selectedInstanceId = prefs[Keys.SELECTED_INSTANCE]
        )
    }

    suspend fun current(): LauncherSettings = settingsFlow.first()

    suspend fun update(transform: (LauncherSettings) -> LauncherSettings) {
        val next = transform(current())
        context.vertexSettingsStore.edit { prefs ->
            prefs[Keys.RAM_MB] = next.ramAllocationMb.coerceIn(512, maxSafeRamAllocationMb())
            prefs[Keys.RENDERER] = next.rendererBackend.id
            prefs[Keys.RESOLUTION_SCALE] = next.resolutionScale.coerceIn(0.4f, 1.5f)
            prefs[Keys.CUSTOM_JVM_ARGS] = next.customJvmArgs
            prefs[Keys.SHOW_FPS_OVERLAY] = next.showFpsOverlay
            prefs[Keys.SHOW_MEM_OVERLAY] = next.showMemoryOverlay
            prefs[Keys.ACCENT_COLOR] = next.accentColorHex
            prefs[Keys.GYRO_ENABLED] = next.gyroAimEnabled
            prefs[Keys.GYRO_SENSITIVITY] = next.gyroSensitivity.coerceIn(0.2f, 3.0f)
            prefs[Keys.MOUSE_SENSITIVITY] = next.mouseSensitivity.coerceIn(0.2f, 3.0f)
            prefs[Keys.TOUCH_OPACITY] = next.touchControlOpacity.coerceIn(0.15f, 1.0f)
            prefs[Keys.FULLSCREEN] = next.sustainFullscreen
            prefs[Keys.KEEP_SCREEN_ON] = next.keepScreenOn
            prefs[Keys.VERIFY_SHA1] = next.verifySha1OnLaunch
            prefs[Keys.CURSEFORGE_KEY] = next.curseForgeApiKey
            prefs[Keys.MS_CLIENT_ID] = next.microsoftClientId.ifBlank { LauncherSettings.DEFAULT_MS_CLIENT_ID }
            if (next.selectedInstanceId != null) {
                prefs[Keys.SELECTED_INSTANCE] = next.selectedInstanceId
            } else {
                prefs.remove(Keys.SELECTED_INSTANCE)
            }
        }
    }

    fun totalDeviceRamMb(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return 4096
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return (memInfo.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(1024)
    }

    fun maxSafeRamAllocationMb(): Int {
        val total = totalDeviceRamMb()
        return when {
            total <= 3072 -> (total * 0.45).toInt()
            total <= 6144 -> (total * 0.55).toInt()
            else -> (total * 0.65).toInt().coerceAtMost(8192)
        }.coerceAtLeast(768)
    }

    fun recommendedDefaultRamMb(): Int {
        val maxSafe = maxSafeRamAllocationMb()
        return (maxSafe * 0.6).toInt().coerceIn(1024, 3072)
    }
}
