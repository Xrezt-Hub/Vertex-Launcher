package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CpuAbi(val abiName: String, val jvmArchDir: String) {
    ARM64_V8A("arm64-v8a", "aarch64"),
    ARMEABI_V7A("armeabi-v7a", "arm"),
    X86_64("x86_64", "amd64");

    companion object {
        fun detect(supportedAbis: Array<String>): CpuAbi {
            for (abi in supportedAbis) {
                entries.firstOrNull { it.abiName.equals(abi, ignoreCase = true) }?.let { return it }
            }
            return ARM64_V8A
        }
    }
}

@Serializable
enum class JavaMajorVersion(
    val major: Int,
    val displayName: String,
    val folderName: String
) {
    JAVA_8(8, "Java 8 (Legacy 1.7–1.16.5)", "jre8"),
    JAVA_17(17, "Java 17 (1.17–1.20.4)", "jre17"),
    JAVA_21(21, "Java 21 (1.20.5–1.21+)", "jre21");

    companion object {
        fun fromMajor(major: Int): JavaMajorVersion = when {
            major <= 8 -> JAVA_8
            major <= 17 -> JAVA_17
            else -> JAVA_21
        }
    }
}

@Serializable
data class JavaRuntimeSpec(
    val version: JavaMajorVersion,
    val abi: CpuAbi,
    val downloadUrl: String,
    val sha1: String,
    val installedPath: String? = null,
    val isInstalled: Boolean = false
)
