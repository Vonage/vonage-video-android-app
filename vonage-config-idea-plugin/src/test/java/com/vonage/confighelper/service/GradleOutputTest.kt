package com.vonage.confighelper.service

import org.junit.Test
import kotlin.test.assertEquals

class GradleOutputTest {

    @Test
    fun `failureSummary returns the what-went-wrong block`() {
        val output = GradleOutput()
        output.append("> Task :app:generateVonageConfig FAILED\n\nFAILURE: Build failed with an exception.\n\n")
        output.append("* What went wrong:\nExecution failed for task ':app:generateVonageConfig'.\n")
        // Output can arrive split mid-line.
        output.append("> Invalid JSON in app-con")
        output.append("fig.json at line 3\n\n* Try:\n> Run with --stacktrace\n\nBUILD FAILED in 2s\n")

        assertEquals(
            listOf(
                "Execution failed for task ':app:generateVonageConfig'.",
                "> Invalid JSON in app-config.json at line 3",
            ),
            output.failureSummary(),
        )
    }

    @Test
    fun `failureSummary falls back to the last lines`() {
        val output = GradleOutput()
        (1..8).forEach { output.append("line $it\n") }
        output.append("\n")

        assertEquals(listOf("line 4", "line 5", "line 6", "line 7", "line 8"), output.failureSummary())
    }

    @Test
    fun `only the most recent lines are kept`() {
        val output = GradleOutput(maxLines = 2)
        output.append("a\nb\nc\n")

        assertEquals(listOf("b", "c"), output.failureSummary())
    }
}
