package com.xrezt.vertexlauncher.core.logging

data class CrashDiagnosis(
    val title: String,
    val cause: String,
    val recommendation: String
)

object CrashAnalyzer {
    fun analyze(logs: List<LogEntry>, exitCode: Int?): CrashDiagnosis? {
        if (exitCode == 0 || (exitCode == null && logs.none { it.level == LogLevel.ERROR })) {
            return null
        }
        val text = logs.joinToString("\n") { it.message }
        return when {
            text.contains("OutOfMemoryError", ignoreCase = true) || exitCode == 137 -> CrashDiagnosis(
                title = "Out of Memory",
                cause = "The JVM exhausted its heap or Android LMK terminated the game process.",
                recommendation = "Adjust RAM allocation in Settings (stay under 60% of device RAM) or reduce render distance."
            )
            text.contains("UnsupportedClassVersionError", ignoreCase = true) -> CrashDiagnosis(
                title = "Incompatible Java Runtime",
                cause = "The selected Minecraft version or mod requires a newer Java bytecode level.",
                recommendation = "Switch runtime to Java 21 for MC 1.20.5+ or Java 17 for MC 1.17–1.20.4."
            )
            text.contains("GLFW_API_UNAVAILABLE", ignoreCase = true) ||
                text.contains("OpenGL", ignoreCase = true) && text.contains("error", ignoreCase = true) -> CrashDiagnosis(
                title = "Graphics / OpenGL Context Failure",
                cause = "The active renderer backend failed to create a compatible OpenGL context.",
                recommendation = "Switch Renderer in Settings (try MobileGlues for 1.21.x or GL4ES for older versions)."
            )
            text.contains("MixinApplyError", ignoreCase = true) ||
                text.contains("ModResolutionException", ignoreCase = true) -> CrashDiagnosis(
                title = "Mod Conflict or Missing Dependency",
                cause = "One or more installed mods failed dependency resolution or Mixin injection.",
                recommendation = "Disable recently added mods in the Mod Manager and verify matching Minecraft/loader versions."
            )
            text.contains("Invalid session", ignoreCase = true) ||
                text.contains("401", ignoreCase = true) -> CrashDiagnosis(
                title = "Authentication Session Expired",
                cause = "Minecraft multiplayer session token is expired or invalid.",
                recommendation = "Open Accounts and refresh your Microsoft sign-in before joining online servers."
            )
            exitCode != null && exitCode != 0 -> CrashDiagnosis(
                title = "Game Process Exited (Code $exitCode)",
                cause = "The JVM or native bridge terminated unexpectedly.",
                recommendation = "Inspect the error lines below or share the log file for deeper debugging."
            )
            else -> null
        }
    }
}
