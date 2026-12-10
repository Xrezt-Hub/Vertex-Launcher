package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LauncherSettings(
    val ramAllocationMb: Int = 2048,
    val defaultRenderer: RendererBackend = RendererBackend.GL4ES,
    val customJvmArgs: String = "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M",
    val resolutionScalePercent: Int = 100,
    val showFpsOverlay: Boolean = true,
    val accentColorArgb: Long = 0xFF38BDF8L,
    val darkTheme: Boolean = true,
    val gyroAimEnabled: Boolean = false,
    val gyroSensitivity: Float = 1.0f,
    val mouseSensitivity: Float = 1.0f,
    val touchControlOpacity: Float = 0.72f,
    val selectedInstanceId: String? = null,
    val curseForgeApiKey: String = "",
    val offlinePlayForOwners: Boolean = false,
    val enableSustainedPerformance: Boolean = true
)
