package com.vonage.confighelper.service

/** Keeps the tail of a Gradle run's output and extracts the reason a failed run gives. */
class GradleOutput(
    private val maxLines: Int = DEFAULT_MAX_LINES,
) {
    private val lines = ArrayDeque<String>()
    private var partial = StringBuilder()

    @Synchronized
    fun append(text: String) {
        partial.append(text)
        var newline = partial.indexOf("\n")
        while (newline >= 0) {
            addLine(partial.substring(0, newline))
            partial = StringBuilder(partial.substring(newline + 1))
            newline = partial.indexOf("\n")
        }
    }

    /**
     * The `* What went wrong:` block Gradle prints on failure, without the surrounding headers.
     * Falls back to the last few non-blank lines when the block is missing (for example when the
     * Gradle daemon itself fails to start).
     */
    @Synchronized
    fun failureSummary(): List<String> {
        val all = lines + listOfNotNull(partial.toString().takeIf { it.isNotBlank() })
        val start = all.indexOfLast { it.trim() == WHAT_WENT_WRONG }
        if (start >= 0) {
            return all.drop(start + 1)
                .takeWhile { line -> SECTION_ENDS.none { line.trim().startsWith(it) } }
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
                .take(MAX_SUMMARY_LINES)
        }
        return all.map { it.trimEnd() }.filter { it.isNotBlank() }.takeLast(FALLBACK_LINES)
    }

    private fun addLine(line: String) {
        lines.addLast(line.trimEnd('\r'))
        if (lines.size > maxLines) lines.removeFirst()
    }

    private companion object {
        const val DEFAULT_MAX_LINES = 400
        const val MAX_SUMMARY_LINES = 15
        const val FALLBACK_LINES = 5
        const val WHAT_WENT_WRONG = "* What went wrong:"
        val SECTION_ENDS = listOf("* Try:", "* Exception is:", "* Get more help", "BUILD FAILED")
    }
}
