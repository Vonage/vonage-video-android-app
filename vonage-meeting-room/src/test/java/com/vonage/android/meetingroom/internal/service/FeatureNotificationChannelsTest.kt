package com.vonage.android.meetingroom.internal.service

import android.app.NotificationManager
import android.os.Build
import com.vonage.android.chat.ChatFeature
import com.vonage.android.screensharing.VonageScreenSharing
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test

class FeatureNotificationChannelsTest {

    private val manager: NotificationManager = mockk()
    private val chatFeature: ChatFeature = mockk(relaxed = true)
    private val screenSharing: VonageScreenSharing = mockk(relaxed = true)

    @Test
    fun `given api 26 or above THEN chat and screen sharing channels are created`() {
        createFeatureNotificationChannels(manager, chatFeature, screenSharing, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)

        verify(exactly = 1) { chatFeature.createNotificationChannel(manager) }
        verify(exactly = 1) { screenSharing.createNotificationChannel(manager) }
    }

    @Test
    fun `given channels already created THEN creating them again is safe`() {
        createFeatureNotificationChannels(manager, chatFeature, screenSharing, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        createFeatureNotificationChannels(manager, chatFeature, screenSharing, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)

        verify(exactly = 2) { chatFeature.createNotificationChannel(manager) }
        verify(exactly = 2) { screenSharing.createNotificationChannel(manager) }
    }

    @Test
    fun `given api below 26 THEN no channel is created`() {
        createFeatureNotificationChannels(manager, chatFeature, screenSharing, Build.VERSION_CODES.N_MR1)

        verify(exactly = 0) { chatFeature.createNotificationChannel(any()) }
        verify(exactly = 0) { screenSharing.createNotificationChannel(any()) }
    }
}
