package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ServerEntry(
    val id: String,
    val name: String,
    val host: String,
    val port: Int = 25565,
    val preferredInstanceId: String? = null,
    val addedEpochMs: Long = System.currentTimeMillis()
) {
    val address: String
        get() = if (port == 25565) host else "$host:$port"
}

@Serializable
data class ServerPingResult(
    val online: Boolean,
    val motd: String = "",
    val playersOnline: Int = 0,
    val playersMax: Int = 0,
    val versionName: String = "",
    val protocolVersion: Int = -1,
    val latencyMs: Long = -1L,
    val faviconBase64: String? = null,
    val error: String? = null
)
