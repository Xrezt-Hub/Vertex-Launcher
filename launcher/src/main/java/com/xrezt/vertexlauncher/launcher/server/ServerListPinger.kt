package com.xrezt.vertexlauncher.launcher.server

import com.xrezt.vertexlauncher.core.model.ServerEntry
import com.xrezt.vertexlauncher.core.model.ServerPingResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ServerListPinger @Inject constructor(
    private val json: Json
) {
    suspend fun ping(server: ServerEntry, timeoutMs: Int = 5000): ServerPingResult =
        withContext(Dispatchers.IO) {
            val socket = Socket()
            try {
                socket.soTimeout = timeoutMs
                socket.connect(InetSocketAddress(server.address, server.port), timeoutMs)

                val out = DataOutputStream(socket.getOutputStream())
                val input = DataInputStream(socket.getInputStream())

                // 1. Handshake packet (Packet ID 0x00, Next State = 1 for Status)
                val handshakeBody = ByteArrayOutputStream().apply {
                    writeVarInt(0x00)
                    writeVarInt(767) // Protocol 1.21.x (accepted universally for SLP)
                    writeMcString(server.address)
                    write((server.port ushr 8) and 0xFF)
                    write(server.port and 0xFF)
                    writeVarInt(1)
                }.toByteArray()
                writeFramedPacket(out, handshakeBody)

                // 2. Status Request packet (Packet ID 0x00)
                writeFramedPacket(out, byteArrayOf(0x00))
                out.flush()

                // 3. Read Status Response
                readVarInt(input) // total packet length
                val packetId = readVarInt(input)
                if (packetId != 0x00) {
                    return@withContext ServerPingResult(
                        serverId = server.id,
                        online = false,
                        errorMessage = "Unexpected packet ID $packetId"
                    )
                }
                val jsonLen = readVarInt(input)
                val jsonBytes = ByteArray(jsonLen)
                input.readFully(jsonBytes)
                val statusJson = String(jsonBytes, StandardCharsets.UTF_8)

                // 4. Ping / Pong latency measurement
                val pingPayload = System.currentTimeMillis()
                val pingStart = System.nanoTime()
                val pingBody = ByteArrayOutputStream().apply {
                    writeVarInt(0x01)
                    DataOutputStream(this).writeLong(pingPayload)
                }.toByteArray()
                writeFramedPacket(out, pingBody)
                out.flush()

                val latencyMs = try {
                    readVarInt(input) // packet length
                    readVarInt(input) // packet id 0x01
                    input.readLong()
                    ((System.nanoTime() - pingStart) / 1_000_000L).coerceAtLeast(1L)
                } catch (_: Exception) {
                    -1L
                }

                parseStatusResponse(server.id, statusJson, latencyMs)
            } catch (ex: Exception) {
                ServerPingResult(
                    serverId = server.id,
                    online = false,
                    errorMessage = ex.message ?: "Unreachable"
                )
            } finally {
                runCatching { socket.close() }
            }
        }

    private fun parseStatusResponse(serverId: String, rawJson: String, latencyMs: Long): ServerPingResult {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: return ServerPingResult(serverId = serverId, online = false, errorMessage = "Invalid status JSON")

        val versionObj = root["version"] as? JsonObject
        val versionName = (versionObj?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val protocol = (versionObj?.get("protocol") as? JsonPrimitive)?.intOrNull ?: -1

        val playersObj = root["players"] as? JsonObject
        val onlineCount = (playersObj?.get("online") as? JsonPrimitive)?.intOrNull ?: 0
        val maxCount = (playersObj?.get("max") as? JsonPrimitive)?.intOrNull ?: 0

        val description = extractPlainMotd(root["description"])
            .replace(Regex("§[0-9a-fk-orA-FK-OR]"), "")
            .trim()

        val favicon = (root["favicon"] as? JsonPrimitive)?.contentOrNull

        return ServerPingResult(
            serverId = serverId,
            online = true,
            motdPlain = description,
            versionName = versionName,
            protocolVersion = protocol,
            playersOnline = onlineCount,
            playersMax = maxCount,
            latencyMs = latencyMs,
            faviconBase64 = favicon
        )
    }

    private fun extractPlainMotd(element: JsonElement?): String {
        if (element == null) return ""
        return when (element) {
            is JsonPrimitive -> element.contentOrNull.orEmpty()
            is JsonObject -> {
                val sb = StringBuilder()
                (element["text"] as? JsonPrimitive)?.contentOrNull?.let { sb.append(it) }
                (element["extra"] as? JsonArray)?.forEach { child ->
                    sb.append(extractPlainMotd(child))
                }
                sb.toString()
            }
            is JsonArray -> element.joinToString("") { extractPlainMotd(it) }
        }
    }

    private fun writeFramedPacket(out: DataOutputStream, payload: ByteArray) {
        val frame = ByteArrayOutputStream()
        frame.writeVarInt(payload.size)
        frame.write(payload)
        out.write(frame.toByteArray())
    }

    private fun ByteArrayOutputStream.writeVarInt(value: Int) {
        var v = value
        while (true) {
            if ((v and 0x7F.inv()) == 0) {
                write(v)
                return
            }
            write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
    }

    private fun ByteArrayOutputStream.writeMcString(str: String) {
        val bytes = str.toByteArray(StandardCharsets.UTF_8)
        writeVarInt(bytes.size)
        write(bytes)
    }

    private fun readVarInt(input: DataInputStream): Int {
        var numRead = 0
        var result = 0
        while (true) {
            val read = input.read()
            if (read == -1) throw EOFException("Unexpected EOF reading VarInt")
            val value = read and 0x7F
            result = result or (value shl (7 * numRead))
            numRead++
            if (numRead > 5) throw IllegalStateException("VarInt exceeds 5 bytes")
            if ((read and 0x80) == 0) break
        }
        return result
    }
}
