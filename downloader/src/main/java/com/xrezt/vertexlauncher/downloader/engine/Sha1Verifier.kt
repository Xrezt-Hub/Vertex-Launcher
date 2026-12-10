package com.xrezt.vertexlauncher.downloader.engine

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

object Sha1Verifier {
    fun computeSha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verify(file: File, expectedSha1: String?): Boolean {
        if (!file.exists() || !file.isFile) return false
        if (expectedSha1.isNullOrBlank()) return file.length() > 0L
        return computeSha1(file).equals(expectedSha1.trim(), ignoreCase = true)
    }
}
