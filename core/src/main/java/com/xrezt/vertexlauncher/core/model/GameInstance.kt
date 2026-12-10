package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ModLoaderType(val id: String, val displayName: String) {
    VANILLA("vanilla", "Vanilla"),
    FABRIC("fabric", "Fabric"),
    QUILT("quilt", "Quilt"),
    FORGE("forge", "Forge"),
    NEOFORGE("neoforge", "NeoForge");

    companion object {
        fun fromId(id: String?): ModLoaderType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: VANILLA
    }
}

@Serializable
data class GameInstance(
    val id: String,
    val name: String,
    val minecraftVersion: String,
    val modLoader: ModLoaderType = ModLoaderType.VANILLA,
    val modLoaderVersion: String? = null,
    val resolvedVersionId: String = minecraftVersion,
    val gameDirPath: String,
    val iconColorHex: Long = 0xFF38BDF8L,
    val rendererOverride: RendererBackend? = null,
    val javaVersionOverride: JavaMajorVersion? = null,
    val ramMbOverride: Int? = null,
    val jvmArgsOverride: String? = null,
    val controlLayoutId: String = "default",
    val isInstalled: Boolean = false,
    val lastPlayedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
