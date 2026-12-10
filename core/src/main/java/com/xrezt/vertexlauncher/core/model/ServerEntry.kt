package com.xrezt.vertexlauncher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ServerEntry(
    val id: String,
    val name: String,
    val address: String,
    val port: Int = 25565,
    val preferredInstanceId: String? = null,
    val sortOrder: Int = 0
) {
    val hostPortString: String
        get() = if (port == 25565) address else "$address:$port"
}

@Serializable
data class ServerPingResult(
    val serverId: String,
    val online: Boolean,
    val motdPlain: String = "",
    val versionName: String = "",
    val protocolVersion: Int = -1,
    val playersOnline: Int = 0,
    val playersMax: Int = 0,
    val latencyMs: Long = -1L,
    val faviconBase64: String? = null,
    val errorMessage: String? = null
)
