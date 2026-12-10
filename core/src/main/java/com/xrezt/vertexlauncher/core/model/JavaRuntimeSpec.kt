package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class JavaRuntimeVersion(
    val major: Int,
    val displayName: String,
    val dirName: String,
    val minMcNote: String
) {
    JAVA_8(8, "OpenJDK 8 (Temurin)", "jre8", "Minecraft 1.16.5 and older"),
    JAVA_17(17, "OpenJDK 17 (Temurin)", "jre17", "Minecraft 1.17 – 1.20.4"),
    JAVA_21(21, "OpenJDK 21 (Temurin)", "jre21", "Minecraft 1.20.5 – 1.21.x+");

    companion object {
        fun forMajor(major: Int): JavaRuntimeVersion = when {
            major <= 8 -> JAVA_8
            major <= 17 -> JAVA_17
            else -> JAVA_21
        }
    }
}

@Serializable
data class JavaRuntimeStatus(
    val version: JavaRuntimeVersion,
    val installed: Boolean,
    val abi: String,
    val path: String,
    val sizeBytes: Long = 0L
)
