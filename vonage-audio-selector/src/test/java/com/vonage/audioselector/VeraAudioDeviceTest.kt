package com.vonage.audioselector

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import com.opentok.android.BaseAudioDevice
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SuppressLint("MissingPermission")
class VeraAudioDeviceTest {

    private val audioManager: AudioManager = mockk {
        // Qualified receiver: MockK's own getProperty() would shadow AudioManager.getProperty()
        every { this@mockk.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) } returns "48000"
        every { this@mockk.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) } returns "480"
    }
    private val context: Context = mockk {
        every { getSystemService(Context.AUDIO_SERVICE) } returns audioManager
    }
    private val audioBus: BaseAudioDevice.AudioBus = mockk(relaxed = true)
    private val streamFactory: AudioStreamFactory = mockk()
    private val uncaught = AtomicReference<Throwable?>()
    private val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

    private lateinit var sut: VeraAudioDevice

    @BeforeEach
    fun setUp() {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        sut = VeraAudioDevice(context, streamFactory, recoveryBackoffMs = 1)
        sut.audioBus = audioBus
    }

    @AfterEach
    fun tearDown() {
        sut.destroyCapturer()
        sut.destroyRenderer()
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
    }

    @Test
    fun `given AudioRecord dead object THEN it is re-created and capture continues`() {
        val dead = audioRecord(AudioRecord.ERROR_DEAD_OBJECT)
        val recreated = audioRecord(READ_BYTES)
        every { streamFactory.createAudioRecord(any()) } returnsMany listOf(dead, recreated)

        assertTrue(sut.initCapturer())
        assertTrue(sut.startCapturer())

        verify(timeout = TIMEOUT_MS) { audioBus.writeCaptureData(any<ByteBuffer>(), any()) }
        verify { dead.release() }
        verify { recreated.startRecording() }
        assertNull(uncaught.get())
    }

    @Test
    fun `given AudioRecord keeps dying THEN capture stops after bounded attempts`() {
        every { streamFactory.createAudioRecord(any()) } answers { audioRecord(AudioRecord.ERROR_DEAD_OBJECT) }

        assertTrue(sut.initCapturer())
        assertTrue(sut.startCapturer())

        verify(atLeast = 1 + DeadObjectRecovery.MAX_ATTEMPTS, timeout = TIMEOUT_MS) {
            streamFactory.createAudioRecord(any())
        }
        Thread.sleep(SETTLE_MS)
        verify(exactly = 1 + DeadObjectRecovery.MAX_ATTEMPTS) { streamFactory.createAudioRecord(any()) }
        verify(exactly = 0) { audioBus.writeCaptureData(any<ByteBuffer>(), any()) }
        assertNull(uncaught.get())
    }

    @Test
    fun `given AudioRecord invalid operation THEN capture stops without re-creating it`() {
        val record = audioRecord(AudioRecord.ERROR_INVALID_OPERATION)
        every { streamFactory.createAudioRecord(any()) } returns record

        assertTrue(sut.initCapturer())
        assertTrue(sut.startCapturer())

        verify(timeout = TIMEOUT_MS) { record.read(any<ByteArray>(), any(), any()) }
        Thread.sleep(SETTLE_MS)
        verify(exactly = 1) { record.read(any<ByteArray>(), any(), any()) }
        verify(exactly = 1) { streamFactory.createAudioRecord(any()) }
        verify { record.release() }
        assertTrue(sut.stopCapturer())
        assertFalse(sut.startCapturer())
        assertNull(uncaught.get())
    }

    @Test
    fun `given destroy while capturing THEN capture thread exits`() {
        val record = audioRecord(READ_BYTES)
        every { streamFactory.createAudioRecord(any()) } returns record
        val captureThread = AtomicReference<Thread>()
        val writeEntered = CountDownLatch(1)
        val resumeWrite = CountDownLatch(1)
        every { audioBus.writeCaptureData(any<ByteBuffer>(), any()) } answers {
            captureThread.compareAndSet(null, Thread.currentThread())
            writeEntered.countDown()
            resumeWrite.await()
        }
        val releaseEntered = CountDownLatch(1)
        val resumeRelease = CountDownLatch(1)
        every { record.release() } answers {
            releaseEntered.countDown()
            resumeRelease.await()
        }
        assertTrue(sut.initCapturer())
        assertTrue(sut.startCapturer())
        assertTrue(writeEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

        // Destroy holds the lock while the capture thread passes its shutdown check and blocks on it.
        val destroy = Thread { sut.destroyCapturer() }.apply { start() }
        assertTrue(releaseEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
        resumeWrite.countDown()
        awaitState(captureThread.get(), Thread.State.WAITING)
        resumeRelease.countDown()
        destroy.join(TIMEOUT_MS)

        captureThread.get().join(TIMEOUT_MS)
        assertFalse(captureThread.get().isAlive)
        assertNull(uncaught.get())
    }

    @Test
    fun `given uninitialized AudioRecord THEN init capturer reports failure`() {
        val record = audioRecord(READ_BYTES, state = AudioRecord.STATE_UNINITIALIZED)
        every { streamFactory.createAudioRecord(any()) } returns record

        assertFalse(sut.initCapturer())
        assertFalse(sut.startCapturer())
        verify { record.release() }
    }

    @Test
    fun `given AudioTrack dead object THEN it is re-created and rendering continues`() {
        val dead = audioTrack(AudioTrack.ERROR_DEAD_OBJECT)
        val recreated = audioTrack(0)
        every { streamFactory.createAudioTrack(any()) } returnsMany listOf(dead, recreated)

        assertTrue(sut.initRenderer())
        assertTrue(sut.startRenderer())

        verify(timeout = TIMEOUT_MS) { recreated.write(any<ByteArray>(), any(), any()) }
        verify { dead.release() }
        verify { recreated.play() }
        assertNull(uncaught.get())
    }

    @Test
    fun `given AudioTrack bad value THEN rendering stops without re-creating it`() {
        val track = audioTrack(AudioTrack.ERROR_BAD_VALUE)
        every { streamFactory.createAudioTrack(any()) } returns track

        assertTrue(sut.initRenderer())
        assertTrue(sut.startRenderer())

        verify(timeout = TIMEOUT_MS) { track.write(any<ByteArray>(), any(), any()) }
        Thread.sleep(SETTLE_MS)
        verify(exactly = 1) { track.write(any<ByteArray>(), any(), any()) }
        verify(exactly = 1) { streamFactory.createAudioTrack(any()) }
        verify { track.release() }
        assertTrue(sut.stopRenderer())
        assertFalse(sut.startRenderer())
        assertNull(uncaught.get())
    }

    private fun audioRecord(vararg reads: Int, state: Int = AudioRecord.STATE_INITIALIZED): AudioRecord {
        val next = paced(reads)
        return mockk(relaxed = true) {
            every { this@mockk.state } returns state
            every { read(any<ByteArray>(), any(), any()) } answers { next() }
        }
    }

    private fun audioTrack(vararg writes: Int): AudioTrack {
        val next = paced(writes)
        return mockk(relaxed = true) {
            every { state } returns AudioTrack.STATE_INITIALIZED
            every { write(any<ByteArray>(), any(), any()) } answers { next() }
        }
    }

    private fun awaitState(thread: Thread, state: Thread.State) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (thread.state != state && System.currentTimeMillis() < deadline) {
            Thread.sleep(1)
        }
        assertTrue(thread.state == state, "thread is ${thread.state}, expected $state")
    }

    private fun paced(results: IntArray): () -> Int {
        val queue = ArrayDeque(results.toList())
        return {
            Thread.sleep(PACING_MS)
            if (queue.size > 1) queue.removeFirst() else queue.first()
        }
    }

    private companion object {
        const val READ_BYTES = 882
        const val PACING_MS = 5L
        const val TIMEOUT_MS = 2_000L
        const val SETTLE_MS = 100L
    }
}
