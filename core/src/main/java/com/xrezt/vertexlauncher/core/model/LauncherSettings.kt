package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LauncherSettings(
    val ramAllocationMb: Int = 2048,
    val rendererBackend: RendererBackend = RendererBackend.GL4ES,
    val resolutionScale: Float = 0.85f,
    val customJvmArgs: String = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200",
    val showFpsOverlay: Boolean = true,
    val showMemoryOverlay: Boolean = false,
    val accentColorHex: String = "#38BDF8",
    val gyroAimEnabled: Boolean = false,
    val gyroSensitivity: Float = 1.0f,
    val mouseSensitivity: Float = 1.0f,
    val touchControlOpacity: Float = 0.72f,
    val sustainFullscreen: Boolean = true,
    val keepScreenOn: Boolean = true,
    val verifySha1OnLaunch: Boolean = true,
    val curseForgeApiKey: String = "",
    val microsoftClientId: String = DEFAULT_MS_CLIENT_ID,
    val selectedInstanceId: String? = null
) {
    companion object {
        const val DEFAULT_MS_CLIENT_ID = "00000000402b5328"
    }
}
