package com.xrezt.vertexlauncher.core.logging

import com.xrezt.vertexlauncher.core.storage.LauncherPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class LogLevel { INFO, WARN, ERROR, GAME }

data class LogEntry(
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
)

@Singleton
class LogBus @Inject constructor(
    private val paths: LauncherPaths
) {
    private val maxEntries = 2000
    private val buffer = ArrayDeque<LogEntry>(maxEntries)
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _lastExitCode = MutableStateFlow<Int?>(null)
    val lastExitCode: StateFlow<Int?> = _lastExitCode.asStateFlow()

    fun log(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(
            timestamp = synchronized(timeFormat) { timeFormat.format(Date()) },
            level = level,
            tag = tag,
            message = message
        )
        synchronized(lock) {
            if (buffer.size >= maxEntries) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
        runCatching {
            paths.latestLogFile().appendText("[${entry.timestamp}] [${entry.level}/${entry.tag}] ${entry.message}\n")
        }
    }

    fun info(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = log(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = log(LogLevel.ERROR, tag, message)
    fun game(message: String) = log(LogLevel.GAME, "Minecraft", message)

    fun recordExitCode(code: Int) {
        _lastExitCode.value = code
        if (code != 0) {
            error("Process", "Game exited abnormally with code $code")
        } else {
            info("Process", "Game exited cleanly (code 0)")
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
            _lastExitCode.value = null
        }
        runCatching { paths.latestLogFile().writeText("") }
    }

    fun exportFullLog(): String = synchronized(lock) {
        buffer.joinToString("\n") { "[${it.timestamp}] [${it.level}/${it.tag}] ${it.message}" }
    }

    fun writeCrashReportFile(): File {
        val out = File(paths.logsDir, "vertex-crash-${System.currentTimeMillis()}.log")
        out.writeText(exportFullLog())
        return out
    }
}
