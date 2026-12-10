package com.xrezt.vertexlauncher.core.logging

import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class LogLevel(val badge: String) {
    DEBUG("D"),
    INFO("I"),
    WARN("W"),
    ERROR("E"),
    GAME("MC")
}

data class LogEntry(
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
) {
    fun formatLine(): String = "[$timestamp] [${level.badge}/$tag] $message"
}

@Singleton
class LogBus @Inject constructor(
    private val paths: LauncherPaths
) {
    private val maxEntries = 2000
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun log(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(
            timestamp = synchronized(timeFormat) { timeFormat.format(Date()) },
            level = level,
            tag = tag,
            message = message
        )
        _entries.update { current ->
            val next = if (current.size >= maxEntries) {
                current.drop(current.size - maxEntries + 1) + entry
            } else {
                current + entry
            }
            next
        }
        appendToDisk(entry)
    }

    fun info(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = log(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = log(LogLevel.ERROR, tag, message)
    fun game(message: String) = log(LogLevel.GAME, "JVM", message)

    fun clear() {
        _entries.value = emptyList()
        synchronized(lock) {
            runCatching { paths.latestLogFile().writeText("") }
        }
    }

    fun exportFullLogText(): String =
        _entries.value.joinToString(separator = "\n") { it.formatLine() }

    private fun appendToDisk(entry: LogEntry) {
        synchronized(lock) {
            runCatching {
                FileWriter(paths.latestLogFile(), true).use { writer ->
                    writer.appendLine(entry.formatLine())
                }
            }
        }
    }
}
