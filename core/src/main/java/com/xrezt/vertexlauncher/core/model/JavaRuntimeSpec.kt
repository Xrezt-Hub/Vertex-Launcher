package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class JavaMajorVersion(
    val major: Int,
    val folderName: String,
    val displayName: String
) {
    JAVA_8(8, "jre8", "Java 8 (Legacy 1.7 - 1.16.5)"),
    JAVA_17(17, "jre17", "Java 17 (1.17 - 1.20.4)"),
    JAVA_21(21, "jre21", "Java 21 (1.20.5 - 1.21+)");

    companion object {
        fun fromMajor(major: Int): JavaMajorVersion = when {
            major <= 8 -> JAVA_8
            major <= 17 -> JAVA_17
            else -> JAVA_21
        }
    }
}

@Serializable
enum class CpuAbi(val androidAbi: String, val runtimeArchTag: String) {
    ARM64_V8A("arm64-v8a", "aarch64"),
    ARMEABI_V7A("armeabi-v7a", "arm"),
    X86_64("x86_64", "x86_64");

    companion object {
        fun fromSupportedAbis(abis: Array<String>): CpuAbi {
            return when {
                abis.contains("arm64-v8a") -> ARM64_V8A
                abis.contains("armeabi-v7a") -> ARMEABI_V7A
                abis.contains("x86_64") -> X86_64
                else -> ARM64_V8A
            }
        }
    }
}

@Serializable
data class JavaRuntimeSpec(
    val version: JavaMajorVersion,
    val abi: CpuAbi,
    val downloadUrl: String,
    val sha1: String,
    val sizeBytes: Long,
    val installedPath: String? = null
) {
    val isInstalled: Boolean
        get() = !installedPath.isNullOrBlank()
}
