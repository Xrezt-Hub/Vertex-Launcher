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
        fun fromId(id: String): ModLoaderType =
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
    val gameDir: String,
    val iconColorHex: Long = 0xFF38BDF8,
    val rendererOverride: RendererBackend? = null,
    val ramAllocationMbOverride: Int? = null,
    val jvmArgsOverride: String? = null,
    val javaVersionOverride: Int? = null,
    val controlLayoutId: String = "default",
    val isInstalled: Boolean = false,
    val lastPlayedEpochMs: Long = 0L,
    val createdEpochMs: Long = System.currentTimeMillis()
)
