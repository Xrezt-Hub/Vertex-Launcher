package com.xrezt.vertexlauncher.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.xrezt.vertexlauncher.core.model.GameInstance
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
    val gameDir: String,
    val iconColorHex: Long,
    val rendererOverride: String?,
    val ramAllocationMbOverride: Int?,
    val jvmArgsOverride: String?,
    val javaVersionOverride: Int?,
    val controlLayoutId: String,
    val isInstalled: Boolean,
    val lastPlayedEpochMs: Long,
    val createdEpochMs: Long
)

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val preferredInstanceId: String?,
    val addedEpochMs: Long
)

fun InstanceEntity.toDomain(): GameInstance = GameInstance(
    id = id,
    name = name,
    minecraftVersion = minecraftVersion,
    modLoader = ModLoaderType.fromId(modLoader),
    modLoaderVersion = modLoaderVersion,
    gameDir = gameDir,
    iconColorHex = iconColorHex,
    rendererOverride = rendererOverride?.let { RendererBackend.fromId(it) },
    ramAllocationMbOverride = ramAllocationMbOverride,
    jvmArgsOverride = jvmArgsOverride,
    javaVersionOverride = javaVersionOverride,
    controlLayoutId = controlLayoutId,
    isInstalled = isInstalled,
    lastPlayedEpochMs = lastPlayedEpochMs,
    createdEpochMs = createdEpochMs
)

fun GameInstance.toEntity(): InstanceEntity = InstanceEntity(
    id = id,
    name = name,
    minecraftVersion = minecraftVersion,
    modLoader = modLoader.id,
    modLoaderVersion = modLoaderVersion,
    gameDir = gameDir,
    iconColorHex = iconColorHex,
    rendererOverride = rendererOverride?.id,
    ramAllocationMbOverride = ramAllocationMbOverride,
    jvmArgsOverride = jvmArgsOverride,
    javaVersionOverride = javaVersionOverride,
    controlLayoutId = controlLayoutId,
    isInstalled = isInstalled,
    lastPlayedEpochMs = lastPlayedEpochMs,
    createdEpochMs = createdEpochMs
)

fun ServerEntity.toDomain(): ServerEntry = ServerEntry(
    id = id,
    name = name,
    host = host,
    port = port,
    preferredInstanceId = preferredInstanceId,
    addedEpochMs = addedEpochMs
)

fun ServerEntry.toEntity(): ServerEntity = ServerEntity(
    id = id,
    name = name,
    host = host,
    port = port,
    preferredInstanceId = preferredInstanceId,
    addedEpochMs = addedEpochMs
)
