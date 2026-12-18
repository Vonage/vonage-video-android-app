package com.vonage.android.meetingroom.internal.viewmodel

import android.content.Context
import com.vonage.android.fx.data.BackgroundsResult
import com.vonage.android.fx.data.GetBackgroundsUseCase
import com.vonage.android.fx.data.UserBackgroundRepository
import com.vonage.android.kotlin.VonageVideoClient
import com.vonage.android.kotlin.model.CameraType
import com.vonage.android.meetingroom.MainDispatcherRule
import com.vonage.android.meetingroom.api.MeetingRoomConfiguration
import com.vonage.android.meetingroom.api.MeetingRoomFeature
import com.vonage.android.meetingroom.api.MeetingRoomPrebuilt
import com.vonage.android.meetingroom.api.PublisherSettings
import com.vonage.android.meetingroom.api.SessionKeyHolder
import com.vonage.android.meetingroom.internal.container.MeetingRoomContainer
import com.vonage.android.meetingroom.internal.service.MeetingRoomForegroundServiceHandler
import com.vonage.android.settings.CallSettingsHolder
import com.vonage.android.vera.api.session.SessionApi
import com.vonage.audioselector.AudioDevicesHandler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

/** How [PublisherSettings] reach the publisher config; general behavior lives in [MeetingRoomViewModelTest]. */
class MeetingRoomViewModelPublisherSettingsTest {

    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule()

    private val context: Context = mockk(relaxed = true)
    private val container: MeetingRoomContainer = mockk(relaxed = true)
    private val prebuilt: MeetingRoomPrebuilt = mockk(relaxed = true)
    private val sessionApi: SessionApi = mockk {
        coEvery { getSession(ROOM_NAME) } returns Result.failure(Exception("not needed"))
    }
    private val videoClient: VonageVideoClient = mockk(relaxed = true)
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

    @BeforeEach
    fun setUp() {
        every { container.prebuilt } returns prebuilt
        every { container.sessionApi } returns sessionApi
        every { container.sessionKeyHolder } returns SessionKeyHolder()
        every { container.videoClient } returns videoClient
        every { container.foregroundServiceHandler } returns foregroundServiceHandler
        every { container.audioDevicesHandler } returns audioDevicesHandler
        every { container.callSettingsHolder } returns CallSettingsHolder()
        every { container.getBackgroundsUseCase } returns getBackgroundsUseCase

        every { prebuilt.roomName } returns ROOM_NAME
        every { prebuilt.configuration } returns MeetingRoomConfiguration()
        every { prebuilt.enabledFeatures } returns MeetingRoomFeature.all
        every { prebuilt.foregroundServiceEnabled } returns true
        every { prebuilt.hangUpCommand } returns MutableSharedFlow()
    }

    @Test
    fun `given back camera in publisher settings when setup then publisher is configured with back camera`() =
        runTest {
            every { prebuilt.publisherSettings } returns PublisherSettings(camera = CameraType.BACK)

            MeetingRoomViewModel(container).setup(context)
            testScheduler.advanceUntilIdle()

            verify { videoClient.configurePublisher(match { it.camera == CameraType.BACK }) }
        }

    @Test
    fun `given default publisher settings when setup then publisher is configured with front camera`() = runTest {
        every { prebuilt.publisherSettings } returns PublisherSettings()

        MeetingRoomViewModel(container).setup(context)
        testScheduler.advanceUntilIdle()

        verify { videoClient.configurePublisher(match { it.camera == CameraType.FRONT }) }
    }

    private companion object {
        const val ROOM_NAME = "room-name"
    }
}
