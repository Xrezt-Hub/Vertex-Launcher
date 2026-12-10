package com.xrezt.vertexlauncher.core.logging

data class CrashDiagnosis(
    val exitCode: Int,
    val title: String,
    val summary: String,
    val suggestion: String
)

object CrashAnalyzer {
    fun analyze(exitCode: Int, logLines: List<String>): CrashDiagnosis {
        val joined = logLines.takeLast(250).joinToString("\n")
        return when {
            joined.contains("OutOfMemoryError", ignoreCase = true) || exitCode == 137 -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Out of Memory",
                summary = "The JVM or Android LMKD ran out of available memory.",
                suggestion = "Lower RAM allocation in Settings to stay within 60% of total device RAM, or reduce render distance."
            )
            joined.contains("UnsupportedClassVersionError", ignoreCase = true) -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Java Version Mismatch",
                summary = "This Minecraft version or mod requires a newer Java runtime.",
                suggestion = "Switch the instance runtime to Java 21 for 1.20.5+ or Java 17 for 1.17–1.20.4."
            )
            joined.contains("GLFW", ignoreCase = true) && joined.contains("UnsatisfiedLinkError", ignoreCase = true) -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Native Bridge Library Error",
                summary = "LWJGL could not resolve a native GLFW symbol.",
                suggestion = "Verify libvertex_glfw.so is packaged for your device ABI and switch renderer to GL4ES."
            )
            joined.contains("GL_INVALID_OPERATION", ignoreCase = true) ||
                joined.contains("EGL_BAD", ignoreCase = true) ||
                joined.contains("Vulkan", ignoreCase = true) && joined.contains("failed", ignoreCase = true) -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Graphics Renderer Failure",
                summary = "The selected OpenGL/Vulkan translation backend rejected a graphics call.",
                suggestion = "Switch renderer in Settings (try GL4ES for broad compatibility or MobileGlues for 1.21+)."
            )
            joined.contains("ModResolutionException", ignoreCase = true) ||
                joined.contains("Incompatible mod set", ignoreCase = true) -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Mod Dependency Conflict",
                summary = "One or more installed mods are incompatible with this loader or Minecraft version.",
                suggestion = "Open the Mod Manager to disable recently added mods or install missing dependencies."
            )
            exitCode == 139 || exitCode == -11 -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Native Segmentation Fault (SIGSEGV)",
                summary = "A native graphics driver or JNI library encountered an invalid memory access.",
                suggestion = "Switch renderer backend and disable experimental shader packs."
            )
            else -> CrashDiagnosis(
                exitCode = exitCode,
                title = "Unexpected Game Exit (Code $exitCode)",
                summary = "Minecraft terminated unexpectedly. Inspect the tail of latest.log for details.",
                suggestion = "Share the crash log from the Logs screen or retry with Vanilla + GL4ES."
            )
        }
    }
}
