package com.xrezt.vertexlauncher.downloader.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class MojangVersionManifest(
    val latest: MojangLatestVersions = MojangLatestVersions(),
    val versions: List<MojangVersionSummary> = emptyList()
)

@Serializable
data class MojangLatestVersions(
    val release: String = "",
    val snapshot: String = ""
)

@Serializable
data class MojangVersionSummary(
    val id: String,
    val type: String,
    val url: String,
    val time: String = "",
    val releaseTime: String = "",
    val sha1: String = ""
)

@Serializable
data class MojangVersionDetail(
    val id: String,
    val inheritsFrom: String? = null,
    val type: String = "release",
    val mainClass: String = "net.minecraft.client.main.Main",
    val minecraftArguments: String? = null,
    val arguments: MojangArguments? = null,
    val assetIndex: MojangAssetIndexRef? = null,
    val assets: String? = null,
    val downloads: MojangDownloads? = null,
    val javaVersion: MojangJavaVersion? = null,
    val libraries: List<MojangLibrary> = emptyList()
)

@Serializable
data class MojangArguments(
    val game: List<JsonElement> = emptyList(),
    val jvm: List<JsonElement> = emptyList()
)

@Serializable
data class MojangAssetIndexRef(
    val id: String,
    val sha1: String = "",
    val size: Long = 0L,
    val totalSize: Long = 0L,
    val url: String
)

@Serializable
data class MojangDownloads(
    val client: MojangDownloadArtifact? = null,
    val server: MojangDownloadArtifact? = null
)

@Serializable
data class MojangDownloadArtifact(
    val path: String? = null,
    val sha1: String = "",
    val size: Long = 0L,
    val url: String = ""
)

@Serializable
data class MojangJavaVersion(
    val component: String = "",
    val majorVersion: Int = 17
)

@Serializable
data class MojangLibrary(
    val name: String,
    val url: String? = null,
    val downloads: MojangLibraryDownloads? = null,
    val rules: List<MojangRule> = emptyList(),
    val natives: Map<String, String> = emptyMap()
)

@Serializable
data class MojangLibraryDownloads(
    val artifact: MojangDownloadArtifact? = null,
    val classifiers: Map<String, MojangDownloadArtifact> = emptyMap()
)

@Serializable
data class MojangRule(
    val action: String = "allow",
    val os: MojangOsRule? = null,
    val features: Map<String, Boolean> = emptyMap()
)

@Serializable
data class MojangOsRule(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null
)

@Serializable
data class MojangAssetIndexFile(
    val objects: Map<String, MojangAssetObject> = emptyMap()
)

@Serializable
data class MojangAssetObject(
    val hash: String,
    val size: Long
)

object MavenCoordinateResolver {
    fun toRelativePath(coordinate: String): String {
        val parts = coordinate.split(":")
        require(parts.size >= 3) { "Invalid Maven coordinate: $coordinate" }
        val groupPath = parts[0].replace('.', '/')
        val artifact = parts[1]
        val versionAndExt = parts[2].split("@")
        val version = versionAndExt[0]
        val classifierAndExt = parts.getOrNull(3)?.split("@")
        val classifier = classifierAndExt?.getOrNull(0)?.takeIf { it.isNotBlank() }
        val ext = classifierAndExt?.getOrNull(1) ?: versionAndExt.getOrNull(1) ?: "jar"
        val fileName = if (classifier != null) {
            "$artifact-$version-$classifier.$ext"
        } else {
            "$artifact-$version.$ext"
        }
        return "$groupPath/$artifact/$version/$fileName"
    }

    fun isLibraryAllowedOnAndroidLinux(rules: List<MojangRule>): Boolean {
        if (rules.isEmpty()) return true
        var allowed = false
        for (rule in rules) {
            val osName = rule.os?.name
            val matchesOs = osName == null || osName.equals("linux", ignoreCase = true)
            if (matchesOs) {
                allowed = rule.action.equals("allow", ignoreCase = true)
            }
        }
        return allowed
    }
}
