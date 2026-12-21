package com.vonage.android.fx.data

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CenterCropDecodeTest {

    @Test
    fun given_a_48MP_photo_and_720p_target_THEN_only_a_budgeted_crop_window_is_decoded() {
        assertCropWithinBudget(ImageFixtures.photo48Mp, 720, 1280, expectedW = 843, expectedH = 1500)
    }

    @Test
    fun given_a_48MP_photo_and_1080p_target_THEN_only_a_budgeted_crop_window_is_decoded() {
        assertCropWithinBudget(ImageFixtures.photo48Mp, 1080, 1920, expectedW = 1687, expectedH = 3000)
    }

    @Test
    fun given_a_panorama_and_1080p_target_THEN_only_a_budgeted_crop_window_is_decoded() {
        assertCropWithinBudget(ImageFixtures.panorama, 1080, 1920, expectedW = 843, expectedH = 1500)
    }

    @Test
    fun given_an_unsupported_region_format_THEN_the_fallback_decode_stays_within_budget() {
        assertCropWithinBudget(ImageFixtures.panoramaBmp, 1080, 1920, expectedW = 10000, expectedH = 750)
    }

    @Test
    fun given_a_48MP_photo_THEN_the_output_is_exactly_the_target() {
        assertOutputIsTarget(ImageFixtures.photo48Mp, 1080, 1920)
        assertOutputIsTarget(ImageFixtures.photo48Mp, 720, 1280)
    }

    @Test
    fun given_a_panorama_THEN_the_output_is_exactly_the_target() {
        assertOutputIsTarget(ImageFixtures.panorama, 1080, 1920)
        assertOutputIsTarget(ImageFixtures.panoramaBmp, 720, 1280)
    }

    @Test
    fun given_an_EXIF_rotated_photo_THEN_the_output_is_an_upright_portrait() {
        val file = ImageFixtures.photo48MpRotated90
        assertEquals(90, readExifRotationDegrees(file::inputStream))

        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))
        val output = checkNotNull(decodeCenterCropped(srcW, srcH, 1080, 1920, file::inputStream))

        assertEquals(1080, output.width)
        assertEquals(1920, output.height)
        // Rotating 90° clockwise moves the stored bottom (blue) to the left and the top (red) to the right.
        assertColor(Color.BLUE, output.getPixel(10, 960))
        assertColor(Color.RED, output.getPixel(1069, 960))
    }

    @Test
    fun given_an_EXIF_rotated_photo_THEN_the_sample_size_uses_the_rotated_target() {
        val file = ImageFixtures.photo48MpRotated90
        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))

        val crop = checkNotNull(decodeSampledCrop(srcW, srcH, 1920, 1080, file::inputStream))

        assertEquals(2000, crop.bitmap.width)
        assertEquals(1125, crop.bitmap.height)
    }

    private fun assertCropWithinBudget(file: File, reqW: Int, reqH: Int, expectedW: Int, expectedH: Int) {
        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))

        val sampled = checkNotNull(decodeSampledCrop(srcW, srcH, reqW, reqH, file::inputStream))

        assertEquals(expectedW, sampled.bitmap.width)
        assertEquals(expectedH, sampled.bitmap.height)
        val budgetBytes = 4L * reqW * reqH * BYTES_PER_PIXEL
        assertTrue(
            "decoded ${sampled.bitmap.width}x${sampled.bitmap.height} exceeds $budgetBytes bytes",
            sampled.bitmap.allocationByteCount <= budgetBytes,
        )
        sampled.bitmap.recycle()
    }

    private fun assertOutputIsTarget(file: File, targetW: Int, targetH: Int) {
        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))

        val output = checkNotNull(decodeCenterCropped(srcW, srcH, targetW, targetH, file::inputStream))

        assertEquals(targetW, output.width)
        assertEquals(targetH, output.height)
        output.recycle()
    }

    private fun assertColor(expected: Int, actual: Int) {
        val tolerance = 40
        assertTrue(
            "expected #%08X, was #%08X".format(expected, actual),
            abs(Color.red(expected) - Color.red(actual)) < tolerance &&
                abs(Color.green(expected) - Color.green(actual)) < tolerance &&
                abs(Color.blue(expected) - Color.blue(actual)) < tolerance,
        )
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
    }
}
