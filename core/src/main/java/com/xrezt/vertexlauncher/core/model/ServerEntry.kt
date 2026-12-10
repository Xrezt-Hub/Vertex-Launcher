package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ServerEntry(
    val id: String,
    val name: String,
    val address: String,
    val port: Int = 25565,
    val preferredInstanceId: String? = null,
    val addedAtEpochMs: Long = System.currentTimeMillis()
) {
    val fullAddress: String
        get() = if (port == 25565) address else "$address:$port"
}

@Serializable
data class ServerPingStatus(
    val serverId: String,
    val online: Boolean,
    val motdPlain: String = "",
    val versionName: String = "",
    val protocolVersion: Int = 0,
    val onlinePlayers: Int = 0,
    val maxPlayers: Int = 0,
    val latencyMs: Long = -1L,
    val faviconBase64: String? = null,
    val errorMessage: String? = null
)
