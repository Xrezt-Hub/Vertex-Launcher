package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RendererBackend(
    val id: String,
    val displayName: String,
    val libraryName: String,
    val description: String,
    val glVersionOverride: String
) {
    GL4ES(
        id = "gl4es",
        displayName = "GL4ES (OpenGL ES 2/3)",
        libraryName = "libgl4es_114.so",
        description = "Fast, widely compatible OpenGL-to-GLES translator. Best for MC 1.8 - 1.20.4.",
        glVersionOverride = "2.1"
    ),
    MOBILE_GLUES(
        id = "mobileglues",
        displayName = "MobileGlues (OpenGL 4.0+)",
        libraryName = "libmobileglues.so",
        description = "High-performance OpenGL 4.0+ over GLES 3.2 with shader support for MC 1.20.5 - 1.21.x.",
        glVersionOverride = "4.0"
    ),
    ZINK(
        id = "zink",
        displayName = "Zink (Mesa Vulkan)",
        libraryName = "libOSMesa_zink.so",
        description = "Desktop OpenGL 4.6 over Vulkan. Requires Adreno/Mali Vulkan 1.1+ driver.",
        glVersionOverride = "4.6"
    ),
    ANGLE(
        id = "angle",
        displayName = "ANGLE (Vulkan/GLES)",
        libraryName = "libGLESv2_angle.so",
        description = "Google ANGLE translation layer for driver stability on Adreno/PowerVR GPUs.",
        glVersionOverride = "3.2"
    );

    companion object {
        fun fromId(id: String): RendererBackend =
            entries.firstOrNull { it.id == id } ?: MOBILE_GLUES
    }
}
