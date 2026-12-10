package com.xrezt.vertexlauncher.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.xrezt.vertexlauncher.core.model.GameInstance
import com.xrezt.vertexlauncher.core.model.JavaMajorVersion
import com.xrezt.vertexlauncher.core.model.ModLoaderType
import com.xrezt.vertexlauncher.core.model.RendererBackend
import com.xrezt.vertexlauncher.core.model.ServerEntry

@Entity(tableName = "instances")
data class InstanceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val minecraftVersion: String,
    val loaderType: String,
    val loaderVersion: String?,
    val resolvedVersionId: String,
    val javaVersionOverride: Int?,
    val rendererOverride: String?,
    val ramAllocationMb: Int?,
    val customJvmArgs: String,
    val resolutionScale: Float,
    val controlLayoutId: String,
    val iconColorHex: String,
    val createdAtEpochMs: Long,
    val lastPlayedEpochMs: Long,
    val totalPlaytimeMinutes: Long,
    val isInstalled: Boolean
) {
    fun toDomain(): GameInstance = GameInstance(
        id = id,
        name = name,
        minecraftVersion = minecraftVersion,
        loaderType = ModLoaderType.fromId(loaderType),
        loaderVersion = loaderVersion,
        resolvedVersionId = resolvedVersionId,
        javaVersionOverride = javaVersionOverride?.let(JavaMajorVersion::fromMajor),
        rendererOverride = rendererOverride?.let(RendererBackend::fromId),
        ramAllocationMb = ramAllocationMb,
        customJvmArgs = customJvmArgs,
        resolutionScale = resolutionScale,
        controlLayoutId = controlLayoutId,
        iconColorHex = iconColorHex,
        createdAtEpochMs = createdAtEpochMs,
        lastPlayedEpochMs = lastPlayedEpochMs,
        totalPlaytimeMinutes = totalPlaytimeMinutes,
        isInstalled = isInstalled
    )

    companion object {
        fun fromDomain(instance: GameInstance): InstanceEntity = InstanceEntity(
            id = instance.id,
            name = instance.name,
            minecraftVersion = instance.minecraftVersion,
            loaderType = instance.loaderType.id,
            loaderVersion = instance.loaderVersion,
            resolvedVersionId = instance.resolvedVersionId,
            javaVersionOverride = instance.javaVersionOverride?.major,
            rendererOverride = instance.rendererOverride?.id,
            ramAllocationMb = instance.ramAllocationMb,
            customJvmArgs = instance.customJvmArgs,
            resolutionScale = instance.resolutionScale,
            controlLayoutId = instance.controlLayoutId,
            iconColorHex = instance.iconColorHex,
            createdAtEpochMs = instance.createdAtEpochMs,
            lastPlayedEpochMs = instance.lastPlayedEpochMs,
            totalPlaytimeMinutes = instance.totalPlaytimeMinutes,
            isInstalled = instance.isInstalled
        )
    }
}

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val address: String,
    val port: Int,
    val preferredInstanceId: String?,
    val addedAtEpochMs: Long
) {
    fun toDomain(): ServerEntry = ServerEntry(
        id = id,
        name = name,
        address = address,
        port = port,
        preferredInstanceId = preferredInstanceId,
        addedAtEpochMs = addedAtEpochMs
    )

    companion object {
        fun fromDomain(entry: ServerEntry): ServerEntity = ServerEntity(
            id = entry.id,
            name = entry.name,
            address = entry.address,
            port = entry.port,
            preferredInstanceId = entry.preferredInstanceId,
            addedAtEpochMs = entry.addedAtEpochMs
        )
    }
}
