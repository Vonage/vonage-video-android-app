package com.vonage.confighelper.service

import com.vonage.confighelper.model.WatchedFile
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GradleRunQueueTest {

    private val queue = GradleRunQueue()

    @Test
    fun `first request starts immediately`() {
        assertEquals(setOf(WatchedFile.CONFIG), queue.request(setOf(WatchedFile.CONFIG)))
        assertTrue(queue.isRunning)
    }

    @Test
    fun `requests during a run are merged into one follow-up batch`() {
        queue.request(setOf(WatchedFile.CONFIG))

        assertNull(queue.request(setOf(WatchedFile.THEME)))
        assertNull(queue.request(setOf(WatchedFile.CONFIG)))

        assertEquals(setOf(WatchedFile.CONFIG, WatchedFile.THEME), queue.finished())
        assertTrue(queue.isRunning)
    }

    @Test
    fun `finishing with nothing pending goes idle`() {
        queue.request(setOf(WatchedFile.THEME))

        assertNull(queue.finished())
        assertFalse(queue.isRunning)
        assertEquals(setOf(WatchedFile.CONFIG), queue.request(setOf(WatchedFile.CONFIG)))
    }

    @Test
    fun `batch lists config before theme so its task runs first`() {
        val batch = queue.request(setOf(WatchedFile.THEME, WatchedFile.CONFIG))

        assertEquals(listOf("generateVonageConfig", "updateTheme"), batch!!.map { it.gradleTask })
    }
}
