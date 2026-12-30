package com.vonage.android.captions

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EnabledCaptionsSignalPluginTest {

    private val testDispatcher = StandardTestDispatcher()
    private val captions: VonageCaptions = mockk(relaxed = true)

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    private fun plugin() = EnabledCaptionsSignalPlugin(captions, testDispatcher)

    @Test
    fun `canHandle should return true only for captions signal type`() {
        val sut = plugin()

        assertTrue(sut.canHandle("captions"))
        assertFalse(sut.canHandle("chat"))
        assertFalse(sut.canHandle("emoji"))
        assertFalse(sut.canHandle(""))
    }

    @Test
    fun `restarted should ask VonageCaptions to restart the own captions`() {
        val sut = plugin()

        sut.handleServerSignal("captions", """{"event":"restarted"}""")

        verify { captions.restartOwnCaptions() }
    }

    @Test
    fun `restartFailed should call onRestartFailed`() = runTest(testDispatcher) {
        coEvery { captions.onRestartFailed() } returns Unit
        val sut = plugin()

        sut.handleServerSignal("captions", """{"event":"restartFailed"}""")
        testDispatcher.scheduler.runCurrent()

        coVerify { captions.onRestartFailed() }
    }

    @Test
    fun `invalid JSON should do nothing`() {
        val sut = plugin()

        sut.handleServerSignal("captions", "not valid json")

        verify(exactly = 0) { captions.restartOwnCaptions() }
        coVerify(exactly = 0) { captions.onRestartFailed() }
    }

    @Test
    fun `an unknown event should do nothing`() {
        val sut = plugin()

        sut.handleServerSignal("captions", """{"event":"somethingElse"}""")

        verify(exactly = 0) { captions.restartOwnCaptions() }
        coVerify(exactly = 0) { captions.onRestartFailed() }
    }

    @Test
    fun `a valid event under another signal type should do nothing`() {
        val sut = plugin()

        sut.handleServerSignal("chat", """{"event":"restarted"}""")

        verify(exactly = 0) { captions.restartOwnCaptions() }
    }

    @Test
    fun `handleSignal carrying a signal with a source connection should do nothing`() {
        val sut = plugin()

        sut.handleSignal("captions", """{"event":"restarted"}""", "Alice", false)

        verify(exactly = 0) { captions.restartOwnCaptions() }
        coVerify(exactly = 0) { captions.onRestartFailed() }
    }
}
