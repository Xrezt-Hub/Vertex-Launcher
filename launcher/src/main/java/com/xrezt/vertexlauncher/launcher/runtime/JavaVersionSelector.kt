package com.xrezt.vertexlauncher.launcher.runtime

import com.xrezt.vertexlauncher.core.model.GameInstance
import com.xrezt.vertexlauncher.core.model.JavaMajorVersion
import com.xrezt.vertexlauncher.downloader.model.MojangVersionDetail
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JavaVersionSelector @Inject constructor() {

    fun selectRuntime(
        instance: GameInstance,
        versionDetail: MojangVersionDetail?
    ): JavaMajorVersion {
        instance.javaVersionOverride?.let { return it }

        versionDetail?.javaVersion?.majorVersion?.let { declaredMajor ->
            if (declaredMajor > 0) {
                return JavaMajorVersion.fromMajor(declaredMajor)
            }
        }

        return selectByMinecraftVersionString(instance.minecraftVersion)
    }

    fun selectByMinecraftVersionString(mcVersion: String): JavaMajorVersion {
        val cleaned = mcVersion.substringBefore("-").trim()
        val parts = cleaned.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size < 2) return JavaMajorVersion.JAVA_21
        val minor = parts[1]
        val patch = parts.getOrNull(2) ?: 0
        return when {
            minor <= 16 -> JavaMajorVersion.JAVA_8
            minor < 20 || (minor == 20 && patch < 5) -> JavaMajorVersion.JAVA_17
            else -> JavaMajorVersion.JAVA_21
        }
    }
}
