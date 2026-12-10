package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RendererBackend(
    val id: String,
    val displayName: String,
    val description: String,
    val requiresVulkan: Boolean,
    val nativeLibraryName: String,
    val glVersionOverride: String
) {
    GL4ES(
        id = "gl4es",
        displayName = "GL4ES (OpenGL ES 2/3)",
        description = "Broadest device compatibility. Translates OpenGL 2.1/3.x to OpenGL ES.",
        requiresVulkan = false,
        nativeLibraryName = "libgl4es_114.so",
        glVersionOverride = "3.2"
    ),
    ZINK_VULKAN(
        id = "zink",
        displayName = "Zink (Mesa Vulkan)",
        description = "Desktop OpenGL 4.6 via Vulkan. Best for modern shaders and Adreno/Turnip GPUs.",
        requiresVulkan = true,
        nativeLibraryName = "libOSMesa.so",
        glVersionOverride = "4.6"
    ),
    MOBILE_GLUES(
        id = "mobileglues",
        displayName = "MobileGlues / ANGLE",
        description = "High-performance OpenGL 4.0+ translation layer optimized for Minecraft 1.20+ and Sodium.",
        requiresVulkan = false,
        nativeLibraryName = "libmobileglues.so",
        glVersionOverride = "4.0"
    );

    companion object {
        fun fromId(id: String): RendererBackend =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GL4ES
    }
}
