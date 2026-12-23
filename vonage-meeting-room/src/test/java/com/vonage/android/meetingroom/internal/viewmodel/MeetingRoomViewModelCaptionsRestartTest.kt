package com.vonage.android.meetingroom.internal.viewmodel

import app.cash.turbine.test
import com.vonage.android.captions.CaptionsNotice
import com.vonage.android.captions.CaptionsUiState
import com.vonage.android.captions.VonageCaptions
import com.vonage.android.meetingroom.MainDispatcherRule
import com.vonage.android.meetingroom.api.MeetingRoomConfiguration
import com.vonage.android.meetingroom.api.MeetingRoomFeature
import com.vonage.android.meetingroom.api.MeetingRoomPrebuilt
import com.vonage.android.meetingroom.api.PublisherSettings
import com.vonage.android.meetingroom.internal.container.MeetingRoomContainer
import com.vonage.android.meetingroom.internal.service.MeetingRoomForegroundServiceHandler
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

/**
 * Restart notice handling in [MeetingRoomViewModel]: a `RESTART_FAILED` notice from
 * [VonageCaptions.notices] resets the captions button and shows a self-clearing toast.
 * General behavior lives in [MeetingRoomViewModelTest].
 */
class MeetingRoomViewModelCaptionsRestartTest {

    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule()

    private val container: MeetingRoomContainer = mockk(relaxed = true)
    private val prebuilt: MeetingRoomPrebuilt = mockk(relaxed = true)
    private val vonageCaptions: VonageCaptions = mockk(relaxed = true)
    private val notices = MutableSharedFlow<CaptionsNotice>(extraBufferCapacity = 1)
    private val foregroundServiceHandler: MeetingRoomForegroundServiceHandler = mockk(relaxed = true) {
        every { actions } returns MutableSharedFlow()
    }

    @BeforeEach
    fun setUp() {
        every { container.prebuilt } returns prebuilt
        every { container.vonageCaptions } returns vonageCaptions
        every { container.foregroundServiceHandler } returns foregroundServiceHandler
        every { vonageCaptions.notices } returns notices

        every { prebuilt.roomName } returns ANY_ROOM_NAME
        every { prebuilt.configuration } returns MeetingRoomConfiguration()
        every { prebuilt.publisherSettings } returns PublisherSettings()
        every { prebuilt.enabledFeatures } returns MeetingRoomFeature.all
        every { prebuilt.foregroundServiceEnabled } returns false
        every { prebuilt.hangUpCommand } returns MutableSharedFlow()
    }

    @Test
    fun `given a RESTART_FAILED notice then resets captions state and shows the notice`() = runTest {
        val sut = MeetingRoomViewModel(container)
        testScheduler.advanceUntilIdle() // let the notices collector in init start before emitting

        sut.uiState.test {
            awaitItem()

            notices.emit(CaptionsNotice.RESTART_FAILED)

            val state = awaitItem()
            assertEquals(CaptionsUiState.IDLE, state.captionsUiState)
            assertEquals(CaptionsNotice.RESTART_FAILED, state.captionsNotice)
        }
    }

    @Test
    fun `given a RESTART_FAILED notice then it is cleared after the overlay delay`() = runTest {
        val sut = MeetingRoomViewModel(container)
        testScheduler.advanceUntilIdle() // let the notices collector in init start before emitting

        sut.uiState.test {
            awaitItem()

            notices.emit(CaptionsNotice.RESTART_FAILED)
            assertEquals(CaptionsNotice.RESTART_FAILED, awaitItem().captionsNotice)

            testScheduler.advanceTimeBy(6000L)
            assertEquals(null, awaitItem().captionsNotice)
        }
    }

    private companion object {
        const val ANY_ROOM_NAME = "room-name"
    }
}
