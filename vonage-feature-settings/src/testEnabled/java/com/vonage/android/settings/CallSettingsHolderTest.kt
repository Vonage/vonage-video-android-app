package com.vonage.android.settings

import com.vonage.android.kotlin.model.CallFacade
import com.vonage.android.kotlin.model.CaptureFrameRate
import com.vonage.android.kotlin.model.CaptureResolution
import com.vonage.android.kotlin.model.DegradationPreference
import com.vonage.android.kotlin.model.VideoBitrateConfig
import com.vonage.android.kotlin.model.VideoBitratePreset
import com.vonage.android.kotlin.model.VideoEffect
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeCallSettingsStorage(
    private val initial: PersistedCallSettings = PersistedCallSettings(),
) : CallSettingsStorage {
    var saved: PersistedCallSettings? = null
    override suspend fun load() = initial
    override suspend fun save(settings: PersistedCallSettings) { saved = settings }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CallSettingsHolderTest {

    private val testScope = TestScope(UnconfinedTestDispatcher())
    private val sut = CallSettingsHolder(scope = testScope)

    // region defaults

    @Test
    fun `initial state has expected defaults`() {
        assertNull(sut.call.value)
        assertTrue(sut.senderStatsEnabled.value)
        assertTrue(sut.opusDtxEnabled.value)
        assertEquals(VideoBitratePreset.DEFAULT, sut.videoBitrateConfig.value.preset)
        assertEquals(DegradationPreference.NOT_SET, sut.degradationPreference.value)
        assertEquals(CaptureFrameRate.FPS_15, sut.captureFrameRate.value)
        assertNull(sut.captureResolution.value)
        assertTrue(sut.publisherAudioFallbackEnabled.value)
        assertTrue(sut.subscriberAudioFallbackEnabled.value)
    }

    // endregion

    // region update methods

    @Test
    fun `when updateSenderStatsEnabled then value is updated`() {
        sut.updateSenderStatsEnabled(false)
        assertEquals(false, sut.senderStatsEnabled.value)
    }

    @Test
    fun `when updateOpusDtx then value is updated`() {
        sut.updateOpusDtx(false)
        assertEquals(false, sut.opusDtxEnabled.value)
    }

    @Test
    fun `when updateVideoBitrateConfig then value is updated`() {
        val config = VideoBitrateConfig(
            preset = VideoBitratePreset.CUSTOM,
            maxBitrate = 5_000,
        )
        sut.updateVideoBitrateConfig(config)
        assertEquals(config, sut.videoBitrateConfig.value)
    }

    @Test
    fun `when updateVideoBitrateConfig with bound call then delegates to call`() {
        val call: CallFacade = mockk(relaxed = true)
        sut.bind(call)

        val config = VideoBitrateConfig(
            preset = VideoBitratePreset.CUSTOM,
            maxBitrate = 3_000,
        )
        sut.updateVideoBitrateConfig(config)

        verify { call.setVideoBitrate(config) }
    }

    @Test
    fun `when updateVideoBitrateConfig without bound call then does not throw`() {
        val config = VideoBitrateConfig(
            preset = VideoBitratePreset.CUSTOM,
            maxBitrate = 3_000,
        )
        sut.updateVideoBitrateConfig(config)
        assertEquals(config, sut.videoBitrateConfig.value)
    }

    @Test
    fun `when updateDegradationPreference then value is updated`() {
        sut.updateDegradationPreference(DegradationPreference.MAINTAIN_FRAME_RATE)
        assertEquals(DegradationPreference.MAINTAIN_FRAME_RATE, sut.degradationPreference.value)
    }

    @Test
    fun `when updateDegradationPreference with bound call then delegates to call`() {
        val call: CallFacade = mockk(relaxed = true)
        sut.bind(call)

        sut.updateDegradationPreference(DegradationPreference.MAINTAIN_RESOLUTION)

        verify { call.setDegradationPreference(DegradationPreference.MAINTAIN_RESOLUTION) }
    }

    @Test
    fun `when updateCaptureFrameRate then value is updated`() {
        sut.updateCaptureFrameRate(CaptureFrameRate.FPS_30)
        assertEquals(CaptureFrameRate.FPS_30, sut.captureFrameRate.value)
    }

    @Test
    fun `when updateCaptureResolution then value is updated`() {
        sut.updateCaptureResolution(CaptureResolution.HIGH)
        assertEquals(CaptureResolution.HIGH, sut.captureResolution.value)
    }

    @Test
    fun `when updateCaptureResolution with null then value is null`() {
        sut.updateCaptureResolution(CaptureResolution.MEDIUM)
        sut.updateCaptureResolution(null)
        assertNull(sut.captureResolution.value)
    }

    @Test
    fun `when updatePublisherAudioFallback then value is updated`() {
        sut.updatePublisherAudioFallback(false)
        assertEquals(false, sut.publisherAudioFallbackEnabled.value)
    }

    @Test
    fun `when updateSubscriberAudioFallback then value is updated`() {
        sut.updateSubscriberAudioFallback(false)
        assertEquals(false, sut.subscriberAudioFallbackEnabled.value)
    }

    // endregion

    // region bind

    @Test
    fun `when bind then call is set`() {
        val call: CallFacade = mockk(relaxed = true)
        sut.bind(call)
        assertEquals(call, sut.call.value)
    }

    // endregion

    // region clearCall

    @Test
    fun `when clearCall then only call reference is cleared`() {
        val call: CallFacade = mockk(relaxed = true)
        sut.bind(call)
        sut.updateSenderStatsEnabled(false)
        sut.updateOpusDtx(false)
        val customConfig = VideoBitrateConfig(preset = VideoBitratePreset.CUSTOM, maxBitrate = 9_999)
        sut.updateVideoBitrateConfig(customConfig)
        sut.updateDegradationPreference(DegradationPreference.MAINTAIN_FRAME_RATE)
        sut.updateCaptureFrameRate(CaptureFrameRate.FPS_30)
        sut.updateCaptureResolution(CaptureResolution.HIGH_1080P)
        sut.updatePublisherAudioFallback(false)
        sut.updateSubscriberAudioFallback(false)

        sut.clearCall()

        // Call reference is cleared
        assertNull(sut.call.value)
        // But user preferences remain
        assertEquals(false, sut.senderStatsEnabled.value)
        assertEquals(false, sut.opusDtxEnabled.value)
        assertEquals(customConfig, sut.videoBitrateConfig.value)
        assertEquals(DegradationPreference.MAINTAIN_FRAME_RATE, sut.degradationPreference.value)
        assertEquals(CaptureFrameRate.FPS_30, sut.captureFrameRate.value)
        assertEquals(CaptureResolution.HIGH_1080P, sut.captureResolution.value)
        assertEquals(false, sut.publisherAudioFallbackEnabled.value)
        assertEquals(false, sut.subscriberAudioFallbackEnabled.value)
    }

    // endregion

    // region publisherPreferences

    @Test
    fun `initial publisherPreferences are empty`() {
        assertEquals(PublisherPreferences(), sut.publisherPreferences.value)
    }

    @Test
    fun `when updatePublisherPreferences then storage receives them`() = runTest {
        val fake = FakeCallSettingsStorage()
        val holder = CallSettingsHolder(storage = fake, scope = this)
        advanceUntilIdle()
        val preferences = PublisherPreferences(publishAudio = false, publishVideo = true, videoEffect = VideoEffect.BlurHigh)

        holder.updatePublisherPreferences(preferences)
        advanceUntilIdle()

        assertEquals(preferences, holder.publisherPreferences.value)
        assertEquals(preferences, fake.saved?.publisherPreferences)
    }

    @Test
    fun `given stored publisherPreferences when awaitLoaded then they are restored`() = runTest {
        val preferences = PublisherPreferences(publishAudio = true, videoEffect = VideoEffect.BlurLow)
        val fake = FakeCallSettingsStorage(initial = PersistedCallSettings(publisherPreferences = preferences))
        val holder = CallSettingsHolder(storage = fake, scope = TestScope(StandardTestDispatcher(testScheduler)))

        holder.awaitLoaded()

        assertEquals(preferences, holder.publisherPreferences.value)
    }

    // endregion

    // region storage

    @Test
    fun `when updateCaptureFrameRate then storage receives save with new value`() = runTest {
        val fake = FakeCallSettingsStorage()
        val holder = CallSettingsHolder(storage = fake, scope = this)
        advanceUntilIdle() // let init load complete

        holder.updateCaptureFrameRate(CaptureFrameRate.FPS_30)
        advanceUntilIdle()

        assertEquals(CaptureFrameRate.FPS_30, fake.saved?.captureFrameRate)
    }

    @Test
    fun `given storage with persisted values then holder restores them on init`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val testScope = TestScope(dispatcher)
        val persisted = PersistedCallSettings(
            captureFrameRate = CaptureFrameRate.FPS_30,
            captureResolution = CaptureResolution.HIGH,
            opusDtxEnabled = false,
            senderStatsEnabled = false,
        )
        val fake = FakeCallSettingsStorage(initial = persisted)

        val holder = CallSettingsHolder(storage = fake, scope = testScope)
        testScope.advanceUntilIdle()

        assertEquals(CaptureFrameRate.FPS_30, holder.captureFrameRate.value)
        assertEquals(CaptureResolution.HIGH, holder.captureResolution.value)
        assertEquals(false, holder.opusDtxEnabled.value)
        assertEquals(false, holder.senderStatsEnabled.value)
    }

    @Test
    fun `when updateOpusDtx then storage receives save with new value`() = runTest {
        val fake = FakeCallSettingsStorage()
        val holder = CallSettingsHolder(storage = fake, scope = this)
        advanceUntilIdle() // let init load complete

        holder.updateOpusDtx(false)
        advanceUntilIdle()

        assertEquals(false, fake.saved?.opusDtxEnabled)
    }

    // endregion

    // region captions translation

    @Test
    fun `initial captionsTranslationLanguage is null`() {
        assertNull(sut.captionsTranslationLanguage.value)
    }

    @Test
    fun `when updateCaptionsTranslationLanguage with bound call then value is updated and applied`() {
        val call: CallFacade = mockk(relaxed = true)
        sut.bind(call)

        sut.updateCaptionsTranslationLanguage("es-ES")

        assertEquals("es-ES", sut.captionsTranslationLanguage.value)
        verify { call.setCaptionsTranslationLanguage("es-ES") }
    }

    @Test
    fun `when updateCaptionsTranslationLanguage with null then spoken language is restored`() {
        val call: CallFacade = mockk(relaxed = true)
        sut.bind(call)
        sut.updateCaptionsTranslationLanguage("es-ES")

        sut.updateCaptionsTranslationLanguage(null)

        assertNull(sut.captionsTranslationLanguage.value)
        verify { call.setCaptionsTranslationLanguage(null) }
    }

    @Test
    fun `when updateCaptionsTranslationLanguage then storage receives save with new value`() = runTest {
        val fake = FakeCallSettingsStorage()
        val holder = CallSettingsHolder(storage = fake, scope = this)
        advanceUntilIdle()

        holder.updateCaptionsTranslationLanguage("fr-FR")
        advanceUntilIdle()

        assertEquals("fr-FR", fake.saved?.captionsTranslationLanguage)
    }

    @Test
    fun `given stored captionsTranslationLanguage when bind then it is applied after loading`() = runTest {
        val fake = FakeCallSettingsStorage(initial = PersistedCallSettings(captionsTranslationLanguage = "de-DE"))
        val holder = CallSettingsHolder(storage = fake, scope = this)
        val call: CallFacade = mockk(relaxed = true)

        holder.bind(call)
        advanceUntilIdle()

        assertEquals("de-DE", holder.captionsTranslationLanguage.value)
        verify { call.setCaptionsTranslationLanguage("de-DE") }
    }

    // endregion

    // region captions translation not allowed

    @Test
    fun `given translation not allowed when storage has a language then it is ignored`() = runTest {
        val fake = FakeCallSettingsStorage(initial = PersistedCallSettings(captionsTranslationLanguage = "es-ES"))
        val holder = CallSettingsHolder(storage = fake, scope = this, captionsTranslationAllowed = false)

        holder.awaitLoaded()

        assertNull(holder.captionsTranslationLanguage.value)
    }

    @Test
    fun `given translation not allowed when bind then language is not applied to call`() = runTest {
        val fake = FakeCallSettingsStorage(initial = PersistedCallSettings(captionsTranslationLanguage = "es-ES"))
        val holder = CallSettingsHolder(storage = fake, scope = this, captionsTranslationAllowed = false)
        val call: CallFacade = mockk(relaxed = true)

        holder.bind(call)
        advanceUntilIdle()

        verify(exactly = 0) { call.setCaptionsTranslationLanguage(any()) }
    }

    @Test
    fun `given translation not allowed when updateCaptionsTranslationLanguage then it is ignored`() {
        val holder = CallSettingsHolder(scope = testScope, captionsTranslationAllowed = false)
        val call: CallFacade = mockk(relaxed = true)
        holder.bind(call)

        holder.updateCaptionsTranslationLanguage("es-ES")

        assertNull(holder.captionsTranslationLanguage.value)
        verify(exactly = 0) { call.setCaptionsTranslationLanguage(any()) }
    }

    // endregion
}
