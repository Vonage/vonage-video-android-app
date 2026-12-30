package com.vonage.confighelper.model

import java.time.LocalTime

data class LogEntry(
    val time: LocalTime,
    val message: String,
    val level: LogLevel = LogLevel.INFO
) {
    enum class LogLevel {
        INFO, ERROR, SUCCESS
    }
}
