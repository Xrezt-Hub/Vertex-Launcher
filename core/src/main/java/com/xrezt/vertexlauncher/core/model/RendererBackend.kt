package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RendererBackend(
    val id: String,
    val displayName: String,
    val description: String,
    val nativeLibraryName: String,
    val requiresVulkan: Boolean,
    val maxGlVersion: String
) {
    GL4ES(
        id = "gl4es",
        displayName = "GL4ES (OpenGL ES 2/3)",
        description = "Fast, widely compatible OpenGL 2.1/3.2 translation over GLES. Best default for older GPUs and 1.8–1.20.",
        nativeLibraryName = "libgl4es_114.so",
        requiresVulkan = false,
        maxGlVersion = "3.2"
    ),
    MOBILE_GLUES(
        id = "mobileglues",
        displayName = "MobileGlues / ANGLE",
        description = "Modern OpenGL 4.0+ translation layer optimized for 1.21+ core profile and Iris/Sodium shaders.",
        nativeLibraryName = "libmobileglues.so",
        requiresVulkan = false,
        maxGlVersion = "4.6"
    ),
    ZINK(
        id = "zink",
        displayName = "Zink (Mesa Vulkan)",
        description = "Full desktop OpenGL 4.6 via Vulkan drivers (Adreno Turnip / Mali). Requires Vulkan 1.1+ support.",
        nativeLibraryName = "libOSMesa_zink.so",
        requiresVulkan = true,
        maxGlVersion = "4.6"
    );

    companion object {
        fun fromId(id: String?): RendererBackend =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GL4ES
    }
}
