package com.vonage.android.fx.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.vonage.android.kotlin.model.CaptureResolution
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors

class DefaultUserBackgroundRepositoryTest {

    @TempDir
    lateinit var filesDir: File

    private val contentResolver = mockk<ContentResolver>()
    private val context = mockk<Context>()
    private val uri = mockk<Uri>()
    private val decodeThreads = mutableListOf<String>()
    private val pixelPassSampleSizes = mutableListOf<Int>()

    @BeforeEach
    fun setUp() {
        every { context.filesDir } returns filesDir
        every { context.contentResolver } returns contentResolver
        every { contentResolver.openInputStream(uri) } answers { ByteArrayInputStream(byteArrayOf(1)) }

        mockkStatic(BitmapFactory::class, Bitmap::class)
        every { BitmapFactory.decodeStream(any(), any(), any()) } answers {
            decodeThreads += Thread.currentThread().name
            val options = thirdArg<BitmapFactory.Options>()
            if (options.inJustDecodeBounds) {
                options.outWidth = SOURCE_WIDTH
                options.outHeight = SOURCE_HEIGHT
                null
            } else {
                pixelPassSampleSizes += options.inSampleSize
                bitmapOf(SOURCE_WIDTH / options.inSampleSize, SOURCE_HEIGHT / options.inSampleSize)
            }
        }
        every { Bitmap.createBitmap(any<Bitmap>(), any(), any(), any(), any()) } answers {
            bitmapOf(arg(3), arg(4))
        }
        every { Bitmap.createScaledBitmap(any(), any(), any(), any()) } answers {
            bitmapOf(secondArg(), thirdArg())
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(BitmapFactory::class, Bitmap::class)
    }

    @Test
    fun `given a 48 MP image when saving then it is decoded subsampled on the injected dispatcher`() = runTest {
        // Given
        Executors.newSingleThreadExecutor { Thread(it, DECODE_THREAD) }.asCoroutineDispatcher().use { dispatcher ->
            val sut = DefaultUserBackgroundRepository(context, dispatcher)

            // When
            val result = sut.saveBackground(uri, CaptureResolution.HIGH)

            // Then
            assertNotNull(result)
            assertEquals(listOf(4), pixelPassSampleSizes)
            assertEquals(listOf(DECODE_THREAD, DECODE_THREAD), decodeThreads)
            assertEquals(1, File(filesDir, "user_backgrounds").listFiles()?.size)
        }
    }

    private fun bitmapOf(width: Int, height: Int): Bitmap = mockk(relaxed = true) {
        every { this@mockk.width } returns width
        every { this@mockk.height } returns height
    }

    private companion object {
        const val SOURCE_WIDTH = 8000
        const val SOURCE_HEIGHT = 6000
        const val DECODE_THREAD = "decode-thread"
    }
}
