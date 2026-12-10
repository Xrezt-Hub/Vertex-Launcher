package com.xrezt.vertexlauncher.core.logging

import javax.inject.Inject
import javax.inject.Singleton

data class CrashReportSummary(
    val exitCode: Int,
    val title: String,
    val diagnosis: String,
    val recommendation: String,
    val relevantLines: List<String>
)

@Singleton
class CrashAnalyzer @Inject constructor() {

    fun analyze(exitCode: Int, logLines: List<String>): CrashReportSummary? {
        if (exitCode == 0) return null

        val joined = logLines.joinToString("\n")
        val relevant = logLines.filter { line ->
            line.contains("Exception", ignoreCase = true) ||
                line.contains("Error", ignoreCase = true) ||
                line.contains("FATAL", ignoreCase = true) ||
                line.contains("UnsatisfiedLinkError", ignoreCase = true) ||
                line.contains("SIGSEGV", ignoreCase = true) ||
                line.contains("OutOfMemoryError", ignoreCase = true)
        }.takeLast(20)

        return when {
            joined.contains("OutOfMemoryError", ignoreCase = true) || exitCode == 137 -> CrashReportSummary(
                exitCode = exitCode,
                title = "Out of Memory",
                diagnosis = "The JVM exhausted its allocated heap or Android LMK terminated the process.",
                recommendation = "Increase RAM allocation in Settings (or reduce it if Android killed the app on a low-RAM device) and lower render distance.",
                relevantLines = relevant
            )

            joined.contains("UnsupportedClassVersionError", ignoreCase = true) -> CrashReportSummary(
                exitCode = exitCode,
                title = "Incompatible Java Version",
                diagnosis = "Minecraft or an installed mod requires a newer Java runtime than the one selected.",
                recommendation = "Use Auto Java selection or switch this instance to Java 21 (Minecraft 1.20.5+) or Java 17 (1.17–1.20.4).",
                relevantLines = relevant
            )

            joined.contains("GLFW", ignoreCase = true) && joined.contains("UnsatisfiedLinkError", ignoreCase = true) -> CrashReportSummary(
                exitCode = exitCode,
                title = "Native LWJGL/GLFW Bridge Error",
                diagnosis = "LWJGL could not resolve a native symbol in libvertex_glfw.so.",
                recommendation = "Verify the instance's LWJGL version matches the bundled Android bridge and reinstall instance libraries.",
                relevantLines = relevant
            )

            joined.contains("Vulkan", ignoreCase = true) || joined.contains("Zink", ignoreCase = true) -> CrashReportSummary(
                exitCode = exitCode,
                title = "Graphics Renderer Initialization Failure",
                diagnosis = "The selected Vulkan/Zink renderer failed to initialize on this GPU driver.",
                recommendation = "Switch renderer backend to GL4ES or MobileGlues in Settings.",
                relevantLines = relevant
            )

            joined.contains("ModResolutionException", ignoreCase = true) ||
                joined.contains("Incompatible mods found", ignoreCase = true) -> CrashReportSummary(
                exitCode = exitCode,
                title = "Mod Dependency Conflict",
                diagnosis = "One or more installed mods are incompatible with this Minecraft or loader version.",
                recommendation = "Open the Mods tab and disable recently added mods or install missing dependencies.",
                relevantLines = relevant
            )

            else -> CrashReportSummary(
                exitCode = exitCode,
                title = "Game Process Exited (Code $exitCode)",
                diagnosis = "Minecraft terminated unexpectedly.",
                recommendation = "Inspect the highlighted log lines below or share the full log for troubleshooting.",
                relevantLines = relevant.ifEmpty { logLines.takeLast(15) }
            )
        }
    }
}
