package com.vonage.android.util

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ImageProcessorTest {

    private val context: Context = mockk(relaxed = true)
    private val contentResolver: ContentResolver = mockk(relaxed = true)
    private val testDispatcher: TestDispatcher = UnconfinedTestDispatcher()
    private lateinit var imageProcessor: ImageProcessor

    @BeforeEach
    fun setUp() {
        every { context.contentResolver } returns contentResolver
        imageProcessor = ImageProcessor(context, testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(BitmapFactory::class)
    }

    @Test
    fun `encodeImageToBase64 should return empty string when imageBitmap is null`() = runTest {
        val result = imageProcessor.encodeImageToBase64(null)

        assertEquals("", result)
    }

    @Test
    fun `extractImageFromUri should return failure when content resolver throws exception`() = runTest {
        val uri = mockk<Uri>()
        val exception = IOException("Failed to open input stream")
        every { contentResolver.openInputStream(uri) } throws exception

        val result = imageProcessor.extractImageFromUri(uri)

        assertTrue(result.isFailure)
        assertEquals(exception, result.exceptionOrNull())
    }

    @Test
    fun `extractImageFromUri should handle null input stream gracefully`() = runTest {
        val uri = mockk<Uri>()
        every { contentResolver.openInputStream(uri) } returns null

        val result = imageProcessor.extractImageFromUri(uri)

        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull())
    }

    @Test
    fun `extractImageFromUri should return failure when bitmap decoding returns null`() = runTest {
        val uri = mockk<Uri>()
        val inputStream = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        mockkStatic(BitmapFactory::class)
        every { contentResolver.openInputStream(uri) } returns inputStream
        every { BitmapFactory.decodeStream(any(), any(), any()) } returns null

        val result = imageProcessor.extractImageFromUri(uri)

        assertTrue(result.isFailure)
        val exception = result.exceptionOrNull()
        assertNotNull(exception)
        assertTrue(exception.message?.contains("Unknown error while extracting image from URI") == true)
        unmockkStatic(BitmapFactory::class)
    }

    @Test
    fun `extractImageFromWindow should handle exceptions gracefully`() = runTest {
        val window = mockk<android.view.Window>(relaxed = true)
        val decorView = mockk<android.view.View>(relaxed = true)
        every { window.decorView } returns decorView
        every { decorView.drawingCache } throws RuntimeException("Drawing cache failed")

        val result = imageProcessor.extractImageFromWindow(window)

        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull())
    }

    @ParameterizedTest
    @CsvSource(
        "8000, 6000, 4",
        "6000, 8000, 4",
        "4000, 3000, 2",
        "1080, 2400, 1",
        "2560, 1440, 1",
        "2561, 100, 2",
        "5121, 100, 4",
    )
    fun `calculateInSampleSizeToFit keeps the longest side within the bound`(
        width: Int,
        height: Int,
        expected: Int,
    ) {
        assertEquals(expected, calculateInSampleSizeToFit(width, height, MAX_DIMENSION))
    }

    @Test
    fun `extractImageFromUri given a 48 MP image then decodes it subsampled within the bound`() = runTest {
        val uri = mockk<Uri>()
        every { contentResolver.openInputStream(uri) } answers { ByteArrayInputStream(byteArrayOf(1)) }
        val pixelPassOptions = mockDecodeOf(width = 8000, height = 6000)

        val image = imageProcessor.extractImageFromUri(uri).getOrThrow()

        assertEquals(4, pixelPassOptions.single().inSampleSize)
        assertEquals(2000, image.width)
        assertEquals(1500, image.height)
    }

    @Test
    fun `extractImageFromUri decodes on the injected dispatcher`() = runTest {
        val uri = mockk<Uri>()
        val streamThreads = mutableListOf<String>()
        every { contentResolver.openInputStream(uri) } answers {
            streamThreads += Thread.currentThread().name
            ByteArrayInputStream(byteArrayOf(1))
        }
        mockDecodeOf(width = 100, height = 100)

        Executors.newSingleThreadExecutor { Thread(it, DECODE_THREAD) }.asCoroutineDispatcher().use { dispatcher ->
            ImageProcessor(context, dispatcher).extractImageFromUri(uri).getOrThrow()
        }

        assertEquals(listOf(DECODE_THREAD, DECODE_THREAD), streamThreads)
    }

    /** Fakes [BitmapFactory.decodeStream] for a [width] x [height] source; returns the pixel-pass options. */
    private fun mockDecodeOf(width: Int, height: Int): List<BitmapFactory.Options> {
        val pixelPassOptions = mutableListOf<BitmapFactory.Options>()
        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeStream(any(), any(), any()) } answers {
            val options = thirdArg<BitmapFactory.Options>()
            if (options.inJustDecodeBounds) {
                options.outWidth = width
                options.outHeight = height
                null
            } else {
                pixelPassOptions += options
                mockk<Bitmap> {
                    every { this@mockk.width } returns width / options.inSampleSize
                    every { this@mockk.height } returns height / options.inSampleSize
                }
            }
        }
        return pixelPassOptions
    }

    private companion object {
        const val MAX_DIMENSION = 2560
        const val DECODE_THREAD = "decode-thread"
    }
}
