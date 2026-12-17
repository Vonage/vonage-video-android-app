package com.vonage.android.kotlin.internal

import android.content.Context
import com.vonage.android.kotlin.model.CameraType
import com.vonage.android.kotlin.model.PublisherConfig
import com.vonage.android.kotlin.sdk.VonageCameraFacing
import com.vonage.android.kotlin.sdk.VonagePublisher
import com.vonage.android.kotlin.sdk.VonagePublisherConfig
import com.vonage.android.kotlin.sdk.VonageSdkFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class PublisherFactoryTest {

    private lateinit var mockSdkFactory: VonageSdkFactory
    private lateinit var mockPublisher: VonagePublisher
    private lateinit var mockContext: Context
    private lateinit var publisherFactory: PublisherFactory

    @BeforeEach
    fun setup() {
        mockContext = mockk(relaxed = true)
        mockPublisher = mockk(relaxed = true)
        mockSdkFactory = mockk(relaxed = true) {
            every { createPublisher(any(), any()) } returns mockPublisher
            every { getOptimalResolution(any()) } returns com.vonage.android.kotlin.sdk.VonageCaptureResolution.HIGH
        }
        publisherFactory = PublisherFactory(sdkFactory = mockSdkFactory)
    }

    @Test
    fun `createPublisherState sets publishCaptions to true when config has publishCaptions true`() {
        publisherFactory.init(
            PublisherConfig(
                name = "Test User",
                publishVideo = true,
                publishAudio = true,
                publishCaptions = true,
            ),
        )

        publisherFactory.createPublisherState(mockContext)

        verify { mockPublisher.publishCaptions = true }
    }

    @Test
    fun `createPublisherState sets publishCaptions to false when config has publishCaptions false`() {
        publisherFactory.init(
            PublisherConfig(
                name = "Test User",
                publishVideo = true,
                publishAudio = true,
                publishCaptions = false,
            ),
        )

        publisherFactory.createPublisherState(mockContext)

        verify { mockPublisher.publishCaptions = false }
    }

    @Test
    fun `createPublisherState sets publishCaptions to false when no config is set`() {
        // publisherFactory.init() not called — currentConfig is null
        publisherFactory.createPublisherState(mockContext)

        verify { mockPublisher.publishCaptions = false }
    }

    @Test
    fun `createPublisherState with back camera config requests the back camera and reports BACK`() {
        publisherFactory.init(givenConfig(CameraType.BACK))

        val state = publisherFactory.createPublisherState(mockContext)

        assertEquals(VonageCameraFacing.BACK, capturedSdkConfig().cameraFacing)
        assertEquals(CameraType.BACK, state.camera.value)
    }

    @Test
    fun `createPreviewPublisher with back camera config requests the back camera and reports BACK`() {
        publisherFactory.init(givenConfig(CameraType.BACK))

        val state = publisherFactory.createPreviewPublisher(mockContext)

        assertEquals(VonageCameraFacing.BACK, capturedSdkConfig().cameraFacing)
        assertEquals(CameraType.BACK, state.camera.value)
    }

    @Test
    fun `createPublisherState with unknown camera falls back to the front camera`() {
        publisherFactory.init(givenConfig(CameraType.UNKNOWN))

        val state = publisherFactory.createPublisherState(mockContext)

        assertEquals(VonageCameraFacing.FRONT, capturedSdkConfig().cameraFacing)
        assertEquals(CameraType.FRONT, state.camera.value)
    }

    @Test
    fun `createPublisherState without config uses the front camera`() {
        val state = publisherFactory.createPublisherState(mockContext)

        assertEquals(VonageCameraFacing.FRONT, capturedSdkConfig().cameraFacing)
        assertEquals(CameraType.FRONT, state.camera.value)
    }

    private fun givenConfig(camera: CameraType) = PublisherConfig(
        name = "Test User",
        publishVideo = true,
        publishAudio = true,
        camera = camera,
    )

    private fun capturedSdkConfig(): VonagePublisherConfig {
        val config = slot<VonagePublisherConfig>()
        verify { mockSdkFactory.createPublisher(any(), capture(config)) }
        return config.captured
    }
}
