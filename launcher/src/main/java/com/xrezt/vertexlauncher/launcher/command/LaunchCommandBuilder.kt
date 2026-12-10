package com.xrezt.vertexlauncher.launcher.command

import com.xrezt.vertexlauncher.auth.repository.LaunchSession
import com.xrezt.vertexlauncher.core.model.GameInstance
import com.xrezt.vertexlauncher.core.model.LauncherSettings
import com.xrezt.vertexlauncher.core.model.ServerEntry
import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import com.xrezt.vertexlauncher.downloader.model.MavenCoordinateResolver
import com.xrezt.vertexlauncher.downloader.model.MojangVersionDetail
import com.xrezt.vertexlauncher.downloader.mojang.MojangVersionInstaller
import com.xrezt.vertexlauncher.launcher.renderer.RendererEnvironment
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class BuiltLaunchCommand(
    val jvmArgs: List<String>,
    val envVars: Map<String, String>,
    val workingDir: File,
    val rendererLibName: String
)

@Singleton
class LaunchCommandBuilder @Inject constructor(
    private val paths: LauncherPaths,
    private val versionInstaller: MojangVersionInstaller
) {
    fun build(
        instance: GameInstance,
        versionDetail: MojangVersionDetail,
        session: LaunchSession,
        javaHome: File,
        appNativeLibDir: File,
        rendererEnv: RendererEnvironment,
        settings: LauncherSettings,
        surfaceWidth: Int,
        surfaceHeight: Int,
        quickJoinServer: ServerEntry? = null
    ): BuiltLaunchCommand {
        val ramMb = (instance.ramMbOverride ?: settings.ramAllocationMb).coerceAtLeast(512)
        val minRamMb = (ramMb / 2).coerceAtLeast(256)
        val gameDir = File(instance.gameDirPath).also { it.mkdirs() }
        val clientJar = versionInstaller.resolveClientJarFile(versionDetail)

        // Assemble deduplicated classpath: libraries + client JAR
        val cpEntries = LinkedHashSet<String>()
        for (lib in versionDetail.libraries) {
            if (!MavenCoordinateResolver.isLibraryAllowedOnAndroidLinux(lib.rules)) continue
            val relPath = lib.downloads?.artifact?.path ?: MavenCoordinateResolver.toRelativePath(lib.name)
            val libFile = File(paths.librariesDir, relPath)
            if (libFile.exists()) {
                cpEntries += libFile.absolutePath
            }
        }
        if (clientJar.exists()) {
            cpEntries += clientJar.absolutePath
        }
        val classpath = cpEntries.joinToString(File.pathSeparator)

        val nativeLibPath = listOf(
            appNativeLibDir.absolutePath,
            paths.nativeCacheDir.absolutePath,
            File(javaHome, "lib").absolutePath
        ).joinToString(File.pathSeparator)

        val tokenMap = mapOf(
            "auth_player_name" to session.account.username,
            "version_name" to versionDetail.id,
            "game_directory" to gameDir.absolutePath,
            "assets_root" to paths.assetsDir.absolutePath,
            "game_assets" to paths.assetsDir.absolutePath,
            "assets_index_name" to (versionDetail.assetIndex?.id ?: versionDetail.assets ?: "legacy"),
            "auth_uuid" to session.account.formattedUuid,
            "auth_access_token" to if (session.isOfflineOwnerMode || session.isDemoMode) "0" else session.account.accessToken,
            "clientid" to "VertexLauncher",
            "auth_xuid" to "0",
            "user_type" to if (session.isDemoMode) "legacy" else "msa",
            "version_type" to "Vertex/${instance.modLoader.displayName}",
            "natives_directory" to nativeLibPath,
            "launcher_name" to "VertexLauncher",
            "launcher_version" to "1.0.0",
            "classpath" to classpath,
            "library_directory" to paths.librariesDir.absolutePath,
            "classpath_separator" to File.pathSeparator,
            "resolution_width" to surfaceWidth.toString(),
            "resolution_height" to surfaceHeight.toString()
        )

        val activeFeatures = mapOf(
            "is_demo_user" to session.isDemoMode,
            "has_custom_resolution" to true,
            "is_quick_play_multiplayer" to (quickJoinServer != null && supportsQuickPlay(instance.minecraftVersion))
        )

        val args = mutableListOf<String>()
        args += "java"
        args += "-Xms${minRamMb}M"
        args += "-Xmx${ramMb}M"
        args += "-Djava.library.path=$nativeLibPath"
        args += "-Duser.dir=${gameDir.absolutePath}"
        args += "-Duser.home=${gameDir.absolutePath}"
        args += "-Djna.nosys=true"
        args += "-Dorg.lwjgl.util.Debug=false"
        args += rendererEnv.jvmProperties

        // User / Instance custom JVM args
        val rawCustomArgs = (instance.jvmArgsOverride ?: settings.customJvmArgs).trim()
        if (rawCustomArgs.isNotEmpty()) {
            args += splitShellArgs(rawCustomArgs)
        }

        // Manifest JVM arguments (supports Forge/NeoForge --add-opens / module-path flags)
        val manifestJvmArgs = expandArgumentElements(
            elements = versionDetail.arguments?.jvm.orEmpty(),
            tokens = tokenMap,
            activeFeatures = activeFeatures
        )
        if (manifestJvmArgs.isNotEmpty()) {
            args += manifestJvmArgs
        }

        if (!args.contains("-cp") && !args.contains("-classpath")) {
            args += "-cp"
            args += classpath
        }

        args += versionDetail.mainClass

        // Game arguments (modern structured vs legacy string)
        val gameArgs = if (versionDetail.arguments != null && versionDetail.arguments.game.isNotEmpty()) {
            expandArgumentElements(versionDetail.arguments.game, tokenMap, activeFeatures)
        } else {
            splitShellArgs(versionDetail.minecraftArguments.orEmpty()).map { substituteTokens(it, tokenMap) }
        }
        args += gameArgs

        if (session.isDemoMode && !args.contains("--demo")) {
            args += "--demo"
        }

        if (quickJoinServer != null && !session.isDemoMode) {
            if (supportsQuickPlay(instance.minecraftVersion)) {
                args += "--quickPlayMultiplayer"
                args += "${quickJoinServer.address}:${quickJoinServer.port}"
            } else {
                args += "--server"
                args += quickJoinServer.address
                args += "--port"
                args += quickJoinServer.port.toString()
            }
        }

        val fullEnv = rendererEnv.envVars.toMutableMap().apply {
            put("JAVA_HOME", javaHome.absolutePath)
            put("LD_LIBRARY_PATH", nativeLibPath)
            put("VERTEX_GAME_DIR", gameDir.absolutePath)
            put("VERTEX_SURFACE_WIDTH", surfaceWidth.toString())
            put("VERTEX_SURFACE_HEIGHT", surfaceHeight.toString())
        }

        return BuiltLaunchCommand(
            jvmArgs = args,
            envVars = fullEnv,
            workingDir = gameDir,
            rendererLibName = rendererEnv.nativeLibraryName
        )
    }

    fun supportsQuickPlay(mcVersion: String): Boolean {
        val parts = mcVersion.substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val minor = parts.getOrNull(1) ?: return true
        return minor >= 20
    }

    private fun expandArgumentElements(
        elements: List<JsonElement>,
        tokens: Map<String, String>,
        activeFeatures: Map<String, Boolean>
    ): List<String> {
        val out = mutableListOf<String>()
        for (el in elements) {
            when (el) {
                is JsonPrimitive -> {
                    el.contentOrNull?.let { out += substituteTokens(it, tokens) }
                }
                is JsonObject -> {
                    if (!evaluateArgumentRules(el["rules"] as? JsonArray, activeFeatures)) continue
                    when (val value = el["value"]) {
                        is JsonPrimitive -> value.contentOrNull?.let { out += substituteTokens(it, tokens) }
                        is JsonArray -> value.forEach { item ->
                            (item as? JsonPrimitive)?.contentOrNull?.let { out += substituteTokens(it, tokens) }
                        }
                        else -> Unit
                    }
                }
                else -> Unit
            }
        }
        return out
    }

    private fun evaluateArgumentRules(rules: JsonArray?, activeFeatures: Map<String, Boolean>): Boolean {
        if (rules == null || rules.isEmpty()) return true
        var allowed = false
        for (ruleEl in rules) {
            val obj = ruleEl as? JsonObject ?: continue
            val action = (obj["action"] as? JsonPrimitive)?.contentOrNull ?: "allow"
            val osObj = obj["os"] as? JsonObject
            val osName = (osObj?.get("name") as? JsonPrimitive)?.contentOrNull
            val osMatches = osName == null || osName.equals("linux", ignoreCase = true)

            val featuresObj = obj["features"] as? JsonObject
            val featuresMatch = featuresObj == null || featuresObj.entries.all { (k, v) ->
                val expected = (v as? JsonPrimitive)?.booleanOrNull ?: false
                (activeFeatures[k] ?: false) == expected
            }

            if (osMatches && featuresMatch) {
                allowed = action.equals("allow", ignoreCase = true)
            }
        }
        return allowed
    }

    private fun substituteTokens(input: String, tokens: Map<String, String>): String {
        var result = input
        for ((key, value) in tokens) {
            result = result.replace("\${$key}", value)
        }
        return result
    }

    private fun splitShellArgs(raw: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in raw) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch.isWhitespace() && !inQuotes -> {
                    if (current.isNotEmpty()) {
                        result += current.toString()
                        current.clear()
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }
}
