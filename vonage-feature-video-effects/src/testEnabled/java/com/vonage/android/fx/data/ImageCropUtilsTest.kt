package com.vonage.android.fx.data

import android.graphics.BitmapFactory
import com.vonage.android.kotlin.model.CaptureResolution
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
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

    @ParameterizedTest
    @CsvSource(
        "8000, 6000, 720, 1280, 4",
        "8000, 6000, 1080, 1920, 2",
        "6000, 8000, 720, 1280, 4",
        "6000, 8000, 1080, 1920, 4",
        "4000, 3000, 1080, 1920, 1",
        "20000, 1500, 1080, 1920, 1",
        "1500, 20000, 1080, 1920, 1",
        "720, 1280, 720, 1280, 1",
        "100, 100, 720, 1280, 1",
    )
    fun `calculateInSampleSizeToCover keeps both sides at or above the target`(
        srcW: Int,
        srcH: Int,
        reqW: Int,
        reqH: Int,
        expected: Int,
    ) {
        assertEquals(expected, calculateInSampleSizeToCover(srcW, srcH, reqW, reqH))
    }

    @ParameterizedTest
    @CsvSource(
        "8000, 6000, 1080, 1920, 4",
        "20000, 1500, 720, 1280, 4",
        "20000, 1500, 1080, 1920, 2",
        "1500, 20000, 1080, 1920, 2",
        "20000, 4000, 720, 1280, 8",
        "100, 100, 720, 1280, 1",
    )
    fun `calculateInSampleSizeWithinBudget caps decoded pixels at four times the target`(
        srcW: Int,
        srcH: Int,
        reqW: Int,
        reqH: Int,
        expected: Int,
    ) {
        val sampleSize = calculateInSampleSizeWithinBudget(srcW, srcH, reqW, reqH)

        assertEquals(expected, sampleSize)
        val decodedPixels = ((srcW + sampleSize - 1) / sampleSize).toLong() * ((srcH + sampleSize - 1) / sampleSize)
        assertTrue(decodedPixels <= 4L * reqW * reqH)
    }

    @ParameterizedTest
    @CsvSource(
        "8000, 6000, 2312, 0, 3375, 6000",
        "6000, 8000, 750, 0, 4500, 8000",
        "20000, 1500, 9578, 0, 843, 1500",
        "1500, 20000, 0, 8667, 1500, 2666",
        "1080, 1920, 0, 0, 1080, 1920",
    )
    fun `centerCropRect returns the centered 1080p-ratio window`(
        srcW: Int,
        srcH: Int,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
    ) {
        assertEquals(CropRect(left, top, width, height), centerCropRect(srcW, srcH, 1080, 1920))
    }

    @Test
    fun `given an image when decoding bounds then returns its stored size`() {
        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeStream(any(), any(), any()) } answers {
            thirdArg<BitmapFactory.Options>().apply {
                outWidth = 8000
                outHeight = 6000
            }
            null
        }

        assertEquals(8000 to 6000, decodeImageBounds { ByteArrayInputStream(byteArrayOf(1)) })
    }

    @Test
    fun `given an undecodable stream when decoding bounds then returns null`() {
        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeStream(any(), any(), any()) } returns null

        assertNull(decodeImageBounds { ByteArrayInputStream(byteArrayOf(1)) })
    }

    @Test
    fun `given no stream when decoding bounds then returns null`() {
        assertNull(decodeImageBounds { null })
    }
}
