package com.xrezt.vertexlauncher.launcher.nativebridge

import android.view.Surface
import java.util.concurrent.CopyOnWriteArrayList

object VertexNativeBridge {
    @Volatile
    var isLoaded: Boolean = false
        private set

    private val logListeners = CopyOnWriteArrayList<(String) -> Unit>()

    init {
        isLoaded = try {
            System.loadLibrary("vertex_glfw")
            System.loadLibrary("vertex_jni")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun addLogListener(listener: (String) -> Unit) {
        logListeners.addIfAbsent(listener)
    }

    fun removeLogListener(listener: (String) -> Unit) {
        logListeners.remove(listener)
    }

    @JvmStatic
    fun onNativeLogLine(line: String) {
        for (listener in logListeners) {
            listener(line)
        }
    }

    fun setEnvironment(env: Map<String, String>) {
        if (!isLoaded) return
        env.forEach { (k, v) -> nativeSetEnv(k, v) }
    }

    fun bindSurface(surface: Surface, width: Int, height: Int) {
        if (!isLoaded) return
        nativeBindSurface(surface, width, height)
    }

    fun releaseSurface() {
        if (!isLoaded) return
        nativeReleaseSurface()
    }

    fun updateSurfaceSize(width: Int, height: Int) {
        if (!isLoaded) return
        nativeUpdateSurfaceSize(width, height)
    }

    fun sendKey(glfwKey: Int, scancode: Int, action: Int, mods: Int = 0) {
        if (!isLoaded) return
        nativeSendKey(glfwKey, scancode, action, mods)
    }

    fun sendChar(codepoint: Int) {
        if (!isLoaded) return
        nativeSendChar(codepoint)
    }

    fun sendMouseButton(button: Int, action: Int, mods: Int = 0) {
        if (!isLoaded) return
        nativeSendMouseButton(button, action, mods)
    }

    fun sendCursorPos(x: Double, y: Double) {
        if (!isLoaded) return
        nativeSendCursorPos(x, y)
    }

    fun sendScroll(xOffset: Double, yOffset: Double) {
        if (!isLoaded) return
        nativeSendScroll(xOffset, yOffset)
    }

    fun isCursorGrabbed(): Boolean = if (isLoaded) nativeIsCursorGrabbed() else false

    fun getCurrentFps(): Int = if (isLoaded) nativeGetFps() else 0

    fun requestShutdown() {
        if (!isLoaded) return
        nativeRequestShutdown()
    }

    fun launchJvm(
        libJliPath: String,
        workingDir: String,
        rendererLibName: String,
        args: List<String>
    ): Int {
        if (!isLoaded) return -100
        return nativeLaunchJvm(libJliPath, workingDir, rendererLibName, args.toTypedArray())
    }

    private external fun nativeSetEnv(key: String, value: String)
    private external fun nativeBindSurface(surface: Surface, width: Int, height: Int)
    private external fun nativeReleaseSurface()
    private external fun nativeUpdateSurfaceSize(width: Int, height: Int)
    private external fun nativeSendKey(key: Int, scancode: Int, action: Int, mods: Int)
    private external fun nativeSendChar(codepoint: Int)
    private external fun nativeSendMouseButton(button: Int, action: Int, mods: Int)
    private external fun nativeSendCursorPos(x: Double, y: Double)
    private external fun nativeSendScroll(xOffset: Double, yOffset: Double)
    private external fun nativeIsCursorGrabbed(): Boolean
    private external fun nativeGetFps(): Int
    private external fun nativeRequestShutdown()
    private external fun nativeLaunchJvm(
        libJliPath: String,
        workingDir: String,
        rendererLibName: String,
        args: Array<String>
    ): Int
}
