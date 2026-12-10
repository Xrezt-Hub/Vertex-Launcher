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
    val modLoader: String,
    val modLoaderVersion: String?,
    val resolvedVersionId: String,
    val gameDirPath: String,
    val iconColorHex: Long,
    val rendererOverride: String?,
    val javaVersionOverride: Int?,
    val ramMbOverride: Int?,
    val jvmArgsOverride: String?,
    val controlLayoutId: String,
    val isInstalled: Boolean,
    val lastPlayedAt: Long,
    val createdAt: Long
) {
    fun toDomain(): GameInstance = GameInstance(
        id = id,
        name = name,
        minecraftVersion = minecraftVersion,
        modLoader = ModLoaderType.fromId(modLoader),
        modLoaderVersion = modLoaderVersion,
        resolvedVersionId = resolvedVersionId,
        gameDirPath = gameDirPath,
        iconColorHex = iconColorHex,
        rendererOverride = rendererOverride?.let { RendererBackend.fromId(it) },
        javaVersionOverride = javaVersionOverride?.let { JavaMajorVersion.fromMajor(it) },
        ramMbOverride = ramMbOverride,
        jvmArgsOverride = jvmArgsOverride,
        controlLayoutId = controlLayoutId,
        isInstalled = isInstalled,
        lastPlayedAt = lastPlayedAt,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(instance: GameInstance): InstanceEntity = InstanceEntity(
            id = instance.id,
            name = instance.name,
            minecraftVersion = instance.minecraftVersion,
            modLoader = instance.modLoader.id,
            modLoaderVersion = instance.modLoaderVersion,
            resolvedVersionId = instance.resolvedVersionId,
            gameDirPath = instance.gameDirPath,
            iconColorHex = instance.iconColorHex,
            rendererOverride = instance.rendererOverride?.id,
            javaVersionOverride = instance.javaVersionOverride?.major,
            ramMbOverride = instance.ramMbOverride,
            jvmArgsOverride = instance.jvmArgsOverride,
            controlLayoutId = instance.controlLayoutId,
            isInstalled = instance.isInstalled,
            lastPlayedAt = instance.lastPlayedAt,
            createdAt = instance.createdAt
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
    val sortOrder: Int
) {
    fun toDomain(): ServerEntry = ServerEntry(
        id = id,
        name = name,
        address = address,
        port = port,
        preferredInstanceId = preferredInstanceId,
        sortOrder = sortOrder
    )

    companion object {
        fun fromDomain(server: ServerEntry): ServerEntity = ServerEntity(
            id = server.id,
            name = server.name,
            address = server.address,
            port = server.port,
            preferredInstanceId = server.preferredInstanceId,
            sortOrder = server.sortOrder
        )
    }
}
