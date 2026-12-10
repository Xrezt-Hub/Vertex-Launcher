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
    val loaderType: ModLoaderType = ModLoaderType.VANILLA,
    val loaderVersion: String? = null,
    val resolvedVersionId: String = minecraftVersion,
    val javaVersionOverride: JavaMajorVersion? = null,
    val rendererOverride: RendererBackend? = null,
    val ramAllocationMb: Int? = null,
    val customJvmArgs: String = "",
    val resolutionScale: Float = 1.0f,
    val controlLayoutId: String = "default",
    val iconColorHex: String = "#38BDF8",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastPlayedEpochMs: Long = 0L,
    val totalPlaytimeMinutes: Long = 0L,
    val isInstalled: Boolean = false
) {
    val loaderSummary: String
        get() = if (loaderType == ModLoaderType.VANILLA || loaderVersion.isNullOrBlank()) {
            "Minecraft $minecraftVersion"
        } else {
            "Minecraft $minecraftVersion • ${loaderType.displayName} $loaderVersion"
        }
}
