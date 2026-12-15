package com.vonage.android.meetingroom.internal.viewmodel

import android.content.Context
import com.vonage.android.fx.data.BackgroundsResult
import com.vonage.android.fx.data.GetBackgroundsUseCase
import com.vonage.android.fx.data.UserBackgroundRepository
import com.vonage.android.kotlin.VonageVideoClient
import com.vonage.android.kotlin.model.CallFacade
import com.vonage.android.kotlin.model.PublisherState
import com.vonage.android.kotlin.model.SessionEvent
import com.vonage.android.kotlin.sdk.VonageError
import com.vonage.android.meetingroom.MainDispatcherRule
import com.vonage.android.meetingroom.api.MeetingRoomConfiguration
import com.vonage.android.meetingroom.api.MeetingRoomFeature
import com.vonage.android.meetingroom.api.MeetingRoomPrebuilt
import com.vonage.android.meetingroom.api.PublisherSettings
import com.vonage.android.meetingroom.api.SessionKeyHolder
import com.vonage.android.meetingroom.internal.container.MeetingRoomContainer
import com.vonage.android.meetingroom.internal.service.MeetingRoomForegroundServiceHandler
import com.vonage.android.meetingroom.internal.util.ActivityContextHolder
import com.vonage.android.settings.CallSettingsHolder
import com.vonage.android.vera.api.session.SessionApi
import com.vonage.android.vera.api.session.SessionInfo
import com.vonage.audioselector.AudioDevicesHandler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

/** Repeated [MeetingRoomViewModel.setup] and Retry; general behavior lives in [MeetingRoomViewModelTest]. */
class MeetingRoomViewModelSetupTest {

    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule()

    private val context: Context = mockk(relaxed = true)
    private val container: MeetingRoomContainer = mockk(relaxed = true)
    private val prebuilt: MeetingRoomPrebuilt = mockk(relaxed = true)
    private val sessionApi: SessionApi = mockk()
    private val videoClient: VonageVideoClient = mockk(relaxed = true)
    private val activityContextHolder: ActivityContextHolder = mockk(relaxed = true)
    private val audioDevicesHandler: AudioDevicesHandler = mockk(relaxed = true) {
        every { audioDevicesState } returns mockk(relaxed = true)
    }
    private val foregroundServiceHandler: MeetingRoomForegroundServiceHandler = mockk(relaxed = true) {
        every { actions } returns MutableSharedFlow()
    }
    private val getBackgroundsUseCase: GetBackgroundsUseCase = mockk {
        coEvery { invoke(captureResolution = null) } returns BackgroundsResult(
            persistentListOf(),
            remainingBackgroundSlots = UserBackgroundRepository.MAX_USER_BACKGROUNDS,
        )
    }

    private lateinit var sut: MeetingRoomViewModel

    @BeforeEach
    fun setUp() {
        every { container.prebuilt } returns prebuilt
        every { container.sessionApi } returns sessionApi
        every { container.sessionKeyHolder } returns SessionKeyHolder()
        every { container.videoClient } returns videoClient
        every { container.activityContextHolder } returns activityContextHolder
        every { container.foregroundServiceHandler } returns foregroundServiceHandler
        every { container.audioDevicesHandler } returns audioDevicesHandler
        every { container.callSettingsHolder } returns CallSettingsHolder()
        every { container.getBackgroundsUseCase } returns getBackgroundsUseCase

        every { prebuilt.roomName } returns ROOM_NAME
        every { prebuilt.configuration } returns MeetingRoomConfiguration()
        every { prebuilt.publisherSettings } returns PublisherSettings()
        every { prebuilt.enabledFeatures } returns MeetingRoomFeature.all
        every { prebuilt.foregroundServiceEnabled } returns true
        every { prebuilt.hangUpCommand } returns MutableSharedFlow()

        sut = MeetingRoomViewModel(container)
    }

    @Test
    fun `given connected call when setup runs again then no second session is opened`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.success(SESSION_INFO)
        val call = mockCall()
        every { videoClient.initializeSession(any(), any(), any()) } returns call
        sut.setup(context)
        testScheduler.advanceUntilIdle()

        sut.setup(context)
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 1) { sessionApi.getSession(ROOM_NAME) }
        verify(exactly = 1) { videoClient.initializeSession(any(), any(), any()) }
        verify(exactly = 1) { videoClient.configurePublisher(any()) }
        verify(exactly = 1) { audioDevicesHandler.start() }
        verify(exactly = 0) { call.endSession() }
        verify(exactly = 2) { activityContextHolder.setActivityContext(context) }
        assertEquals(call, sut.uiState.value.call)
    }

    @Test
    fun `given session still being fetched when setup runs again then only one session is opened`() = runTest {
        val session = CompletableDeferred<Result<SessionInfo>>()
        coEvery { sessionApi.getSession(ROOM_NAME) } coAnswers { session.await() }
        every { videoClient.initializeSession(any(), any(), any()) } returns mockCall()

        sut.setup(context)
        testScheduler.advanceUntilIdle()
        sut.setup(context)
        session.complete(Result.success(SESSION_INFO))
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 1) { sessionApi.getSession(ROOM_NAME) }
        verify(exactly = 1) { videoClient.initializeSession(any(), any(), any()) }
    }

    @Test
    fun `given session error when retry then failed session is ended before a new one starts`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.success(SESSION_INFO)
        val failedCall = mockCall(events = flowOf(SessionEvent.Error(VonageError(code = 1, message = "error"))))
        val newCall = mockCall()
        every { videoClient.initializeSession(any(), any(), any()) } returnsMany listOf(failedCall, newCall)
        sut.setup(context)
        testScheduler.advanceUntilIdle()
        assertTrue(sut.uiState.value.isError)

        sut.retry()
        testScheduler.advanceUntilIdle()

        verifyOrder {
            failedCall.endSession()
            videoClient.initializeSession(any(), any(), any())
        }
        verify(exactly = 1) { failedCall.endSession() }
        verify(exactly = 0) { newCall.endSession() }
        verify(exactly = 2) { videoClient.initializeSession(any(), any(), any()) }
        val state = sut.uiState.value
        assertFalse(state.isError)
        assertEquals(null, state.errorMessage)
        assertEquals(newCall, state.call)
    }

    @Test
    fun `given session fetch failed when retry then a new session is opened`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.failure(Exception("Network error"))
        sut.setup(context)
        testScheduler.advanceUntilIdle()
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.success(SESSION_INFO)
        val call = mockCall()
        every { videoClient.initializeSession(any(), any(), any()) } returns call

        sut.retry()
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 2) { sessionApi.getSession(ROOM_NAME) }
        verify(exactly = 1) { videoClient.initializeSession(any(), any(), any()) }
        assertFalse(sut.uiState.value.isError)
        assertEquals(call, sut.uiState.value.call)
    }

    @Test
    fun `given retry in progress when retry is tapped again then only one new session is opened`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.failure(Exception("Network error"))
        sut.setup(context)
        testScheduler.advanceUntilIdle()
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.success(SESSION_INFO)
        every { videoClient.initializeSession(any(), any(), any()) } returns mockCall()

        sut.retry()
        sut.retry()
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 2) { sessionApi.getSession(ROOM_NAME) }
        verify(exactly = 1) { videoClient.initializeSession(any(), any(), any()) }
    }

    @Test
    fun `given failed session when retry then its late events no longer reach the ui state`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.success(SESSION_INFO)
        val failedEvents = MutableSharedFlow<SessionEvent>()
        val failedCall = mockCall(events = failedEvents)
        every { videoClient.initializeSession(any(), any(), any()) } returnsMany listOf(failedCall, mockCall())
        sut.setup(context)
        testScheduler.advanceUntilIdle()
        failedEvents.emit(SessionEvent.Error(VonageError(code = 1, message = "error")))
        testScheduler.advanceUntilIdle()

        sut.retry()
        testScheduler.advanceUntilIdle()
        failedEvents.emit(SessionEvent.Error(VonageError(code = 1, message = "late error")))
        testScheduler.advanceUntilIdle()

        assertFalse(sut.uiState.value.isError)
    }

    @Test
    fun `given connected call when retry then the session is kept`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.success(SESSION_INFO)
        val call = mockCall()
        every { videoClient.initializeSession(any(), any(), any()) } returns call
        sut.setup(context)
        testScheduler.advanceUntilIdle()

        sut.retry()
        testScheduler.advanceUntilIdle()

        verify(exactly = 0) { call.endSession() }
        verify(exactly = 1) { videoClient.initializeSession(any(), any(), any()) }
    }

    @Test
    fun `given ended call when setup or retry then no session is opened`() = runTest {
        coEvery { sessionApi.getSession(ROOM_NAME) } returns Result.failure(Exception("Network error"))
        sut.setup(context)
        testScheduler.advanceUntilIdle()
        sut.endCall()

        sut.retry()
        sut.setup(context)
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 1) { sessionApi.getSession(ROOM_NAME) }
    }

    private fun mockCall(events: Flow<SessionEvent> = flowOf()): CallFacade = mockk(relaxed = true) {
        every { publisher } returns MutableStateFlow<PublisherState?>(null)
        every { participantsCount } returns MutableStateFlow(0)
        every { connect(any()) } returns events
    }

    private companion object {
        const val ROOM_NAME = "room-name"
        val SESSION_INFO = SessionInfo(
            applicationId = "application-id",
            sessionId = "session-id",
            token = "token",
            sessionKey = "session-key",
        )
    }
}
