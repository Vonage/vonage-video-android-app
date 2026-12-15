package com.vonage.android.kotlin

import android.content.Context
import com.vonage.android.kotlin.internal.PublisherFactory
import com.vonage.android.kotlin.sdk.VonageSdkFactory
import com.vonage.android.kotlin.sdk.VonageSession
import com.vonage.logger.LogEvent
import com.vonage.logger.VonageLogger
import com.vonage.logger.vonageLogger
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class VonageVideoClientTest {

    private val logEvents = mutableListOf<LogEvent>()
    private val context: Context = mockk(relaxed = true)
    private val session: VonageSession = mockk(relaxed = true)
    private val sdkFactory: VonageSdkFactory = mockk {
        every { createSession(any(), any(), any()) } returns session
    }

    private val client = VonageVideoClient(
        context = context,
        sdkFactory = sdkFactory,
        signalPlugins = emptyList(),
        publisherFactory = mockk<PublisherFactory>(relaxed = true),
    )

    @BeforeEach
    fun setUp() {
        mockkStatic(LOGGER_FILE_CLASS)
        every { vonageLogger } returns VonageLogger.Builder()
            .addInterceptor { event -> event.also(logEvents::add) }
            .build()
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(LOGGER_FILE_CLASS)
    }

    @Test
    fun `initializeSession never logs the session token`() {
        every { session.capabilities } returns "capabilities"

        client.initializeSession(apiKey = "app-id", sessionId = "session-id", token = TOKEN)

        assertTrue(logEvents.isNotEmpty())
        assertFalse(logEvents.any { TOKEN in it.message })
    }

    private companion object {
        const val LOGGER_FILE_CLASS = "com.vonage.logger.VonageLoggerKt"
        const val TOKEN = "T1==secret-session-token"
    }
}
