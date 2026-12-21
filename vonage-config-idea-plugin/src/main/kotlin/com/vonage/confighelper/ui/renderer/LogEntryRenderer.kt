package com.vonage.confighelper.ui.renderer

import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleTextAttributes
import com.vonage.confighelper.model.LogEntry
import java.time.format.DateTimeFormatter
import javax.swing.JList

/** Renders a log line as a grey timestamp followed by the message, colored by level. */
internal class LogEntryRenderer : ColoredListCellRenderer<LogEntry>() {

    override fun customizeCellRenderer(
        list: JList<out LogEntry>,
        value: LogEntry?,
        index: Int,
        selected: Boolean,
        hasFocus: Boolean,
    ) {
        value ?: return
        append("[${timeFormat.format(value.time)}] ", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        append(value.message, attributesFor(value.level))
    }

    companion object {
        private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
        private val successAttributes = SimpleTextAttributes(
            SimpleTextAttributes.STYLE_PLAIN,
            JBColor(0x1C8731, 0x5FB865),
        )

        fun attributesFor(level: LogEntry.LogLevel): SimpleTextAttributes =
            when (level) {
                LogEntry.LogLevel.INFO -> SimpleTextAttributes.REGULAR_ATTRIBUTES
                LogEntry.LogLevel.SUCCESS -> successAttributes
                LogEntry.LogLevel.ERROR -> SimpleTextAttributes.ERROR_ATTRIBUTES
            }
    }
}
