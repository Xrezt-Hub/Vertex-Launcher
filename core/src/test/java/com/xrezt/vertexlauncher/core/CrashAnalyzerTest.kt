package com.xrezt.vertexlauncher.core

import com.xrezt.vertexlauncher.core.logging.CrashAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CrashAnalyzerTest {

    private val analyzer = CrashAnalyzer()

    @Test
    fun returnsNullOnZeroExitCode() {
        assertNull(analyzer.analyze(0, listOf("Game closed normally")))
    }

    @Test
    fun detectsOutOfMemoryCrash() {
        val summary = analyzer.analyze(
            exitCode = 1,
            logLines = listOf("java.lang.OutOfMemoryError: Java heap space")
        )
        assertNotNull(summary)
        assertEquals("Out of Memory", summary?.title)
    }

    @Test
    fun detectsUnsupportedJavaVersion() {
        val summary = analyzer.analyze(
            exitCode = 1,
            logLines = listOf("java.lang.UnsupportedClassVersionError: compiled by a more recent version")
        )
        assertNotNull(summary)
        assertEquals("Incompatible Java Version", summary?.title)
    }
}
