package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LauncherSettings(
    val ramAllocationMb: Int = 2048,
    val jvmArguments: String = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40",
    val resolutionScale: Float = 0.85f,
    val showFpsOverlay: Boolean = true,
    val rendererBackend: RendererBackend = RendererBackend.MOBILE_GLUES,
    val darkTheme: Boolean = true,
    val accentColorHex: Long = 0xFF38BDF8,
    val gyroAimEnabled: Boolean = false,
    val gyroSensitivity: Float = 1.0f,
    val mouseSensitivity: Float = 1.0f,
    val activeAccountUuid: String? = null,
    val selectedInstanceId: String? = null,
    val curseForgeApiKey: String = ""
)
