package com.xrezt.vertexlauncher.downloader.loaders

import com.xrezt.vertexlauncher.core.model.ModLoaderType
import javax.inject.Inject
import javax.inject.Singleton

data class LoaderVersionOption(
    val loaderType: ModLoaderType,
    val version: String,
    val stable: Boolean = true
)

@Singleton
class ModLoaderInstaller @Inject constructor(
    private val fabricQuiltInstaller: FabricQuiltInstaller,
    private val forgeNeoForgeInstaller: ForgeNeoForgeInstaller
) {
    suspend fun listAvailableVersions(
        loaderType: ModLoaderType,
        minecraftVersion: String
    ): List<LoaderVersionOption> = when (loaderType) {
        ModLoaderType.VANILLA -> emptyList()
        ModLoaderType.FABRIC -> fabricQuiltInstaller.listLoaderVersions(ModLoaderType.FABRIC, minecraftVersion)
        ModLoaderType.QUILT -> fabricQuiltInstaller.listLoaderVersions(ModLoaderType.QUILT, minecraftVersion)
        ModLoaderType.FORGE -> forgeNeoForgeInstaller.listLoaderVersions(ModLoaderType.FORGE, minecraftVersion)
        ModLoaderType.NEOFORGE -> forgeNeoForgeInstaller.listLoaderVersions(ModLoaderType.NEOFORGE, minecraftVersion)
    }

    suspend fun installLoader(
        loaderType: ModLoaderType,
        minecraftVersion: String,
        requestedLoaderVersion: String?,
        onStage: (String, Float) -> Unit = { _, _ -> }
    ): String = when (loaderType) {
        ModLoaderType.VANILLA -> minecraftVersion
        ModLoaderType.FABRIC -> fabricQuiltInstaller.install(
            ModLoaderType.FABRIC,
            minecraftVersion,
            requestedLoaderVersion,
            onStage
        )
        ModLoaderType.QUILT -> fabricQuiltInstaller.install(
            ModLoaderType.QUILT,
            minecraftVersion,
            requestedLoaderVersion,
            onStage
        )
        ModLoaderType.FORGE -> forgeNeoForgeInstaller.install(
            ModLoaderType.FORGE,
            minecraftVersion,
            requestedLoaderVersion,
            onStage
        )
        ModLoaderType.NEOFORGE -> forgeNeoForgeInstaller.install(
            ModLoaderType.NEOFORGE,
            minecraftVersion,
            requestedLoaderVersion,
            onStage
        )
    }
}
