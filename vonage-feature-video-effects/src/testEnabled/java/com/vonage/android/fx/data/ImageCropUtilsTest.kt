package com.vonage.android.fx.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.vonage.android.kotlin.model.CaptureResolution
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

class ImageCropUtilsTest {

    @AfterEach
    fun tearDown() {
        unmockkStatic(BitmapFactory::class)
    }

    @Test
    fun `given LOW resolution when computing portrait dimensions then returns 288 by 352`() {
        // Given
        val resolution = CaptureResolution.LOW

        // When
        val result = portraitDimensionsFor(resolution)

        // Then
        assertEquals(288 to 352, result)
    }

    @Test
    fun `given MEDIUM resolution when computing portrait dimensions then returns 480 by 640`() {
        // Given
        val resolution = CaptureResolution.MEDIUM

        // When
        val result = portraitDimensionsFor(resolution)

        // Then
        assertEquals(480 to 640, result)
    }

    @Test
    fun `given HIGH resolution when computing portrait dimensions then returns 720 by 1280`() {
        // Given
        val resolution = CaptureResolution.HIGH

        // When
        val result = portraitDimensionsFor(resolution)

        // Then
        assertEquals(720 to 1280, result)
    }

    @Test
    fun `given HIGH_1080P resolution when computing portrait dimensions then returns 1080 by 1920`() {
        // Given
        val resolution = CaptureResolution.HIGH_1080P

        // When
        val result = portraitDimensionsFor(resolution)

        // Then
        assertEquals(1080 to 1920, result)
    }

    @Test
    fun `given null resolution when computing portrait dimensions then returns default 720 by 1280`() {
        // Given
        val resolution = null

        // When
        val result = portraitDimensionsFor(resolution)

        // Then
        assertEquals(720 to 1280, result)
    }

    @Test
    fun `given a 48 MP landscape image and HIGH target when computing sample size then returns 4`() {
        assertEquals(4, calculateInSampleSize(8000, 6000, 720, 1280))
    }

    @Test
    fun `given a 48 MP landscape image and HIGH_1080P target when computing sample size then returns 2`() {
        assertEquals(2, calculateInSampleSize(8000, 6000, 1080, 1920))
    }

    @Test
    fun `given a 48 MP portrait image and HIGH target when computing sample size then returns 4`() {
        assertEquals(4, calculateInSampleSize(6000, 8000, 720, 1280))
    }

    @Test
    fun `given an image already at target size when computing sample size then returns 1`() {
        assertEquals(1, calculateInSampleSize(720, 1280, 720, 1280))
    }

    @Test
    fun `given an image smaller than target when computing sample size then returns 1`() {
        assertEquals(1, calculateInSampleSize(100, 100, 720, 1280))
    }

    @Test
    fun `given a 48 MP image when decoding sampled then full resolution is never requested`() {
        // Given
        val decoded = mockk<Bitmap>()
        val pixelPassSampleSizes = mutableListOf<Int>()
        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeStream(any(), any(), any()) } answers {
            val options = thirdArg<BitmapFactory.Options>()
            if (options.inJustDecodeBounds) {
                options.outWidth = 8000
                options.outHeight = 6000
                null
            } else {
                pixelPassSampleSizes += options.inSampleSize
                decoded
            }
        }

        // When
        val result = decodeSampledBitmap(720, 1280) { ByteArrayInputStream(byteArrayOf(1)) }

        // Then
        assertSame(decoded, result)
        assertEquals(listOf(4), pixelPassSampleSizes)
    }

    @Test
    fun `given an undecodable stream when decoding sampled then returns null without a pixel pass`() {
        // Given
        var pixelPasses = 0
        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeStream(any(), any(), any()) } answers {
            if (!thirdArg<BitmapFactory.Options>().inJustDecodeBounds) pixelPasses++
            null
        }

        // When
        val result = decodeSampledBitmap(720, 1280) { ByteArrayInputStream(byteArrayOf(1)) }

        // Then
        assertNull(result)
        assertEquals(0, pixelPasses)
    }

    @Test
    fun `given no stream when decoding sampled then returns null`() {
        // When
        val result = decodeSampledBitmap(720, 1280) { null }

        // Then
        assertNull(result)
    }
}
