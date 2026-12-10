package com.xrezt.vertexlauncher.core.logging

import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class LogLevel(val tag: String) {
    DEBUG("D"),
    INFO("I"),
    WARN("W"),
    ERROR("E")
}

data class LogEntry(
    val timestamp: String,
    val level: LogLevel,
    val source: String,
    val message: String
) {
    fun formatLine(): String = "[$timestamp] [${level.tag}/$source] $message"
}

@Singleton
class LogBus @Inject constructor(
    private val paths: LauncherPaths
) {
    private val maxBufferedLines = 2500
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(maxBufferedLines)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _lastCrashReport = MutableStateFlow<CrashDiagnosis?>(null)
    val lastCrashReport: StateFlow<CrashDiagnosis?> = _lastCrashReport.asStateFlow()

    fun log(level: LogLevel, source: String, message: String) {
        val entry = LogEntry(
            timestamp = timeFormat.format(Date()),
            level = level,
            source = source,
            message = message
        )
        synchronized(lock) {
            if (buffer.size >= maxBufferedLines) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
            appendToDisk(entry.formatLine())
        }
    }

    fun info(source: String, message: String) = log(LogLevel.INFO, source, message)
    fun warn(source: String, message: String) = log(LogLevel.WARN, source, message)
    fun error(source: String, message: String) = log(LogLevel.ERROR, source, message)
    fun debug(source: String, message: String) = log(LogLevel.DEBUG, source, message)

    fun recordExitCode(exitCode: Int) {
        if (exitCode != 0) {
            val snapshot = synchronized(lock) { buffer.map { it.formatLine() } }
            val diagnosis = CrashAnalyzer.analyze(exitCode, snapshot)
            _lastCrashReport.value = diagnosis
            error("Process", "Game exited with code $exitCode (${diagnosis.title}): ${diagnosis.suggestion}")
        } else {
            info("Process", "Game exited cleanly with code 0.")
        }
    }

    fun clearCrashBanner() {
        _lastCrashReport.value = null
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
            _lastCrashReport.value = null
            runCatching { paths.latestLogFile().writeText("") }
        }
    }

    fun exportFullLog(): String = synchronized(lock) {
        buffer.joinToString(separator = "\n") { it.formatLine() }
    }

    private fun appendToDisk(line: String) {
        runCatching {
            FileWriter(paths.latestLogFile(), true).use { writer ->
                writer.appendLine(line)
            }
        }
    }
}
