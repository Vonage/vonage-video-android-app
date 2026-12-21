package com.vonage.android.fx.data

import android.graphics.Color
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.vonage.android.fx.data.ImageFixtures.BOTTOM_LEFT
import com.vonage.android.fx.data.ImageFixtures.BOTTOM_RIGHT
import com.vonage.android.fx.data.ImageFixtures.TOP_LEFT
import com.vonage.android.fx.data.ImageFixtures.TOP_RIGHT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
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
    fun given_no_file_descriptor_THEN_the_fallback_decode_stays_within_budget() {
        assertCropWithinBudget(ImageFixtures.photo48Mp, 720, 1280, expectedW = 2000, expectedH = 1500, openFd = { null })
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
    fun given_an_image_THEN_its_bounds_are_the_stored_size() {
        val file = ImageFixtures.photo48MpWithOrientation(ExifInterface.ORIENTATION_ROTATE_90)

        assertEquals(8000 to 6000, decodeImageBounds(file::inputStream))
    }

    @Test
    fun given_undecodable_bytes_THEN_there_are_no_bounds() {
        assertNull(decodeImageBounds { ByteArrayInputStream(byteArrayOf(1)) })
    }

    @Test
    fun given_no_stream_THEN_there_are_no_bounds() {
        assertNull(decodeImageBounds { null })
    }

    @Test
    fun given_EXIF_ROTATE_90_THEN_the_output_is_rotated_clockwise() {
        assertOriented(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifOrientation(rotationDegrees = 90, isFlipped = false),
            topLeft = BOTTOM_LEFT, topRight = TOP_LEFT, bottomLeft = BOTTOM_RIGHT, bottomRight = TOP_RIGHT,
        )
    }

    @Test
    fun given_EXIF_ROTATE_180_THEN_the_output_is_upside_down() {
        assertOriented(
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifOrientation(rotationDegrees = 180, isFlipped = false),
            topLeft = BOTTOM_RIGHT, topRight = BOTTOM_LEFT, bottomLeft = TOP_RIGHT, bottomRight = TOP_LEFT,
        )
    }

    @Test
    fun given_EXIF_ROTATE_270_THEN_the_output_is_rotated_counterclockwise() {
        assertOriented(
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifOrientation(rotationDegrees = 270, isFlipped = false),
            topLeft = TOP_RIGHT, topRight = BOTTOM_RIGHT, bottomLeft = TOP_LEFT, bottomRight = BOTTOM_LEFT,
        )
    }

    @Test
    fun given_EXIF_FLIP_HORIZONTAL_THEN_the_output_is_mirrored() {
        assertOriented(
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifOrientation(rotationDegrees = 0, isFlipped = true),
            topLeft = TOP_RIGHT, topRight = TOP_LEFT, bottomLeft = BOTTOM_RIGHT, bottomRight = BOTTOM_LEFT,
        )
    }

    @Test
    fun given_EXIF_TRANSPOSE_THEN_the_output_is_mirrored_across_the_main_diagonal() {
        assertOriented(
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifOrientation(rotationDegrees = 270, isFlipped = true),
            topLeft = TOP_LEFT, topRight = BOTTOM_LEFT, bottomLeft = TOP_RIGHT, bottomRight = BOTTOM_RIGHT,
        )
    }

    @Test
    fun given_EXIF_TRANSVERSE_THEN_the_output_is_mirrored_across_the_anti_diagonal() {
        assertOriented(
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifOrientation(rotationDegrees = 90, isFlipped = true),
            topLeft = BOTTOM_RIGHT, topRight = TOP_RIGHT, bottomLeft = BOTTOM_LEFT, bottomRight = TOP_LEFT,
        )
    }

    @Test
    fun given_an_EXIF_rotated_photo_THEN_the_sample_size_uses_the_rotated_target() {
        val file = ImageFixtures.photo48MpWithOrientation(ExifInterface.ORIENTATION_ROTATE_90)
        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))

        val crop = checkNotNull(decodeSampledCrop(srcW, srcH, 1920, 1080, file::inputStream, file.openFd()))

        assertEquals(2000, crop.bitmap.width)
        assertEquals(1125, crop.bitmap.height)
    }

    private fun assertCropWithinBudget(
        file: File,
        reqW: Int,
        reqH: Int,
        expectedW: Int,
        expectedH: Int,
        openFd: () -> ParcelFileDescriptor? = file.openFd(),
    ) {
        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))

        val sampled = checkNotNull(decodeSampledCrop(srcW, srcH, reqW, reqH, file::inputStream, openFd))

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

        val output = checkNotNull(decodeCenterCropped(srcW, srcH, targetW, targetH, file::inputStream, file.openFd()))

        assertEquals(targetW, output.width)
        assertEquals(targetH, output.height)
        output.recycle()
    }

    private fun assertOriented(
        orientation: Int,
        expectedExif: ExifOrientation,
        topLeft: Int,
        topRight: Int,
        bottomLeft: Int,
        bottomRight: Int,
    ) {
        val file = ImageFixtures.photo48MpWithOrientation(orientation)
        assertEquals(expectedExif, readExifOrientation(file::inputStream))
        val (srcW, srcH) = checkNotNull(decodeImageBounds(file::inputStream))

        val output = checkNotNull(decodeCenterCropped(srcW, srcH, 1080, 1920, file::inputStream, file.openFd()))

        assertEquals(1080, output.width)
        assertEquals(1920, output.height)
        assertColor(topLeft, output.getPixel(270, 480))
        assertColor(topRight, output.getPixel(810, 480))
        assertColor(bottomLeft, output.getPixel(270, 1440))
        assertColor(bottomRight, output.getPixel(810, 1440))
        output.recycle()
    }

    private fun File.openFd(): () -> ParcelFileDescriptor? =
        { ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY) }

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
