package com.xrezt.vertexlauncher.launcher.renderer

import android.content.Context
import android.content.pm.PackageManager
import com.xrezt.vertexlauncher.core.logging.LogBus
import com.xrezt.vertexlauncher.core.model.RendererBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class RendererEnvironment(
    val activeBackend: RendererBackend,
    val envVars: Map<String, String>,
    val jvmProperties: List<String>,
    val nativeLibraryName: String
)

@Singleton
class RendererConfigurator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val logBus: LogBus
) {
    fun isVulkanSupported(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, 1)
    }

    fun configure(requested: RendererBackend, nativeLibraryDir: File): RendererEnvironment {
        val effective = if (requested.requiresVulkan && !isVulkanSupported()) {
            logBus.warn("Renderer", "Vulkan 1.1+ unavailable on this device; falling back from Zink to GL4ES.")
            RendererBackend.GL4ES
        } else {
            requested
        }

        val commonEnv = mutableMapOf(
            "POJAV_RENDERER" to effective.id,
            "VERTEX_RENDERER" to effective.id,
            "MESA_GLSL_CACHE_DIR" to File(context.cacheDir, "shader_cache").also { it.mkdirs() }.absolutePath,
            "TMPDIR" to context.cacheDir.absolutePath,
            "HOME" to context.filesDir.absolutePath
        )

        val jvmProps = mutableListOf(
            "-Dorg.lwjgl.glfw.libname=vertex_glfw",
            "-Dorg.lwjgl.system.allocator=system",
            "-Djava.awt.headless=false",
            "-Dvertex.renderer=${effective.id}"
        )

        when (effective) {
            RendererBackend.GL4ES -> {
                commonEnv["LIBGL_ES"] = "2"
                commonEnv["LIBGL_MIPMAP"] = "3"
                commonEnv["LIBGL_NORMALIZE"] = "1"
                commonEnv["LIBGL_SHRINK"] = "2"
                commonEnv["LIBGL_NOINTOVLHACK"] = "1"
                commonEnv["LIBGL_GL"] = "21"
                jvmProps += "-Dorg.lwjgl.opengl.libname=${effective.nativeLibraryName}"
            }
            RendererBackend.MOBILE_GLUES -> {
                commonEnv["LIBGL_ES"] = "3"
                commonEnv["ANGLE_DEFAULT_PLATFORM"] = "vulkan"
                commonEnv["MG_DIR_PATH"] = File(context.filesDir, "mobileglues").also { it.mkdirs() }.absolutePath
                jvmProps += "-Dorg.lwjgl.opengl.libname=${effective.nativeLibraryName}"
                jvmProps += "-Dorg.lwjgl.opengl.maxVersion=4.6"
            }
            RendererBackend.ZINK -> {
                commonEnv["GALLIUM_DRIVER"] = "zink"
                commonEnv["MESA_LOADER_DRIVER_OVERRIDE"] = "zink"
                commonEnv["MESA_GL_VERSION_OVERRIDE"] = "4.6"
                commonEnv["MESA_GLSL_VERSION_OVERRIDE"] = "460"
                commonEnv["MESA_NO_ERROR"] = "1"
                jvmProps += "-Dorg.lwjgl.opengl.libname=${effective.nativeLibraryName}"
                jvmProps += "-Dorg.lwjgl.opengl.maxVersion=4.6"
            }
        }

        val resolvedLib = File(nativeLibraryDir, effective.nativeLibraryName).let { candidate ->
            if (candidate.exists()) candidate.absolutePath else effective.nativeLibraryName
        }

        return RendererEnvironment(
            activeBackend = effective,
            envVars = commonEnv,
            jvmProperties = jvmProps,
            nativeLibraryName = resolvedLib
        )
    }
}
