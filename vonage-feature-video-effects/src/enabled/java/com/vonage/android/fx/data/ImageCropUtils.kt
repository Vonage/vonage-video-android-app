package com.vonage.android.fx.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.vonage.android.kotlin.model.CaptureResolution
import java.io.IOException
import java.io.InputStream

/**
 * Returns the portrait (width x height) dimensions for the given [CaptureResolution].
 *
 * These dimensions are used to center-crop background images to match the publisher's
 * video frame aspect ratio before handing the file path to the SDK transformer.
 */
@Suppress("MagicNumber")
internal fun portraitDimensionsFor(resolution: CaptureResolution?): Pair<Int, Int> =
    when (resolution) {
        CaptureResolution.LOW -> 288 to 352
        CaptureResolution.MEDIUM -> 480 to 640
        CaptureResolution.HIGH, null -> 720 to 1280 // default / most devices
        CaptureResolution.HIGH_1080P -> 1080 to 1920
    }

/**
 * Returns a new [Bitmap] center-cropped **and scaled** to exactly [targetWidth] × [targetHeight].
 * The source bitmap is NOT recycled here — the caller must recycle it after use.
 *
 * - Step 1 (crop): adjust the aspect ratio by trimming the wider dimension.
 * - Step 2 (scale): resize the cropped result to the exact target pixel dimensions.
 *
 * Any intermediate bitmap created during cropping is recycled internally.
 * If the source already has the correct ratio and dimensions, it is returned unchanged
 * (no allocation).
 */
internal fun Bitmap.centerCropTo(targetWidth: Int, targetHeight: Int): Bitmap {
    val srcRatio = width.toFloat() / height.toFloat()
    val dstRatio = targetWidth.toFloat() / targetHeight.toFloat()

    // Step 1: crop to the correct aspect ratio
    val cropped: Bitmap = when {
        srcRatio > dstRatio -> {
            // Source is wider → crop left/right
            val cropWidth = (height * dstRatio).toInt().coerceAtMost(width)
            val left = (width - cropWidth) / 2
            Bitmap.createBitmap(this, left, 0, cropWidth, height)
        }
        srcRatio < dstRatio -> {
            // Source is taller → crop top/bottom
            val cropHeight = (width / dstRatio).toInt().coerceAtMost(height)
            val top = (height - cropHeight) / 2
            Bitmap.createBitmap(this, 0, top, width, cropHeight)
        }
        else -> this // ratios already match — no crop needed
    }

    // Step 2: scale to exact target dimensions (if not already the right size)
    if (cropped.width == targetWidth && cropped.height == targetHeight) return cropped
    val scaled = Bitmap.createScaledBitmap(cropped, targetWidth, targetHeight, true)
    if (cropped !== this) cropped.recycle() // recycle the intermediate crop; caller owns `this`
    return scaled
}

internal fun calculateInSampleSizeToCover(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    var sampleSize = 1
    while (srcWidth / (sampleSize * 2) >= reqWidth && srcHeight / (sampleSize * 2) >= reqHeight) {
        sampleSize *= 2
    }
    return sampleSize
}

// Accepts an upscale along the short axis of extreme aspect ratios in exchange for bounded memory.
internal fun calculateInSampleSizeWithinBudget(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    val budget = PIXEL_BUDGET_FACTOR * reqWidth.toLong() * reqHeight
    var sampleSize = calculateInSampleSizeToCover(srcWidth, srcHeight, reqWidth, reqHeight)
    // Round up, as JPEG scaling does.
    while (ceilDiv(srcWidth, sampleSize).toLong() * ceilDiv(srcHeight, sampleSize) > budget) {
        sampleSize *= 2
    }
    return sampleSize
}

internal data class CropRect(val left: Int, val top: Int, val width: Int, val height: Int)

internal fun centerCropRect(srcWidth: Int, srcHeight: Int, targetWidth: Int, targetHeight: Int): CropRect {
    val srcCross = srcWidth.toLong() * targetHeight
    val dstCross = targetWidth.toLong() * srcHeight
    return when {
        srcCross > dstCross -> {
            val cropWidth = (dstCross / targetHeight).toInt().coerceIn(1, srcWidth)
            CropRect((srcWidth - cropWidth) / 2, 0, cropWidth, srcHeight)
        }
        srcCross < dstCross -> {
            val cropHeight = (srcCross / targetWidth).toInt().coerceIn(1, srcHeight)
            CropRect(0, (srcHeight - cropHeight) / 2, srcWidth, cropHeight)
        }
        else -> CropRect(0, 0, srcWidth, srcHeight)
    }
}

internal fun decodeImageBounds(openStream: () -> InputStream?): Pair<Int, Int>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val stream = openStream() ?: return null
    stream.use { BitmapFactory.decodeStream(it, null, bounds) }
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth to bounds.outHeight else null
}

internal data class ExifOrientation(val rotationDegrees: Int, val isFlipped: Boolean)

internal fun readExifOrientation(openStream: () -> InputStream?): ExifOrientation = try {
    openStream()?.use { stream ->
        val exif = ExifInterface(stream)
        ExifOrientation(exif.rotationDegrees, exif.isFlipped)
    }
} catch (ignored: IOException) {
    null
} ?: ExifOrientation(rotationDegrees = 0, isFlipped = false)

// [openStream] is called once per pass because content-resolver streams cannot be rewound.
internal fun decodeCenterCropped(
    srcWidth: Int,
    srcHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
    openStream: () -> InputStream?,
    openFd: () -> ParcelFileDescriptor?,
): Bitmap? {
    val orientation = readExifOrientation(openStream)
    // BitmapFactory ignores EXIF, so crop and sample in stored pixels and orient at the end.
    val (reqWidth, reqHeight) = if (orientation.rotationDegrees % HALF_TURN_DEGREES == 0) {
        targetWidth to targetHeight
    } else {
        targetHeight to targetWidth
    }
    val (bitmap, crop) = decodeSampledCrop(srcWidth, srcHeight, reqWidth, reqHeight, openStream, openFd)
        ?: return null
    val scaleX = reqWidth.toFloat() / crop.width
    val matrix = Matrix().apply {
        // ExifInterface's rotation applies after a horizontal flip.
        setScale(if (orientation.isFlipped) -scaleX else scaleX, reqHeight.toFloat() / crop.height)
        postRotate(orientation.rotationDegrees.toFloat())
    }
    val result = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height, matrix, true)
    if (result !== bitmap) bitmap.recycle()
    return result
}

internal data class SampledCrop(val bitmap: Bitmap, val crop: CropRect)

internal fun decodeSampledCrop(
    srcWidth: Int,
    srcHeight: Int,
    reqWidth: Int,
    reqHeight: Int,
    openStream: () -> InputStream?,
    openFd: () -> ParcelFileDescriptor?,
): SampledCrop? {
    val crop = centerCropRect(srcWidth, srcHeight, reqWidth, reqHeight)
    decodeRegion(crop, reqWidth, reqHeight, openFd)?.let { region ->
        return SampledCrop(region, CropRect(0, 0, region.width, region.height))
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = calculateInSampleSizeWithinBudget(srcWidth, srcHeight, reqWidth, reqHeight)
    }
    val whole = openStream()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    return SampledCrop(whole, centerCropRect(whole.width, whole.height, reqWidth, reqHeight))
}

private fun decodeRegion(crop: CropRect, reqWidth: Int, reqHeight: Int, openFd: () -> ParcelFileDescriptor?): Bitmap? {
    val options = BitmapFactory.Options().apply {
        inSampleSize = calculateInSampleSizeToCover(crop.width, crop.height, reqWidth, reqHeight)
    }
    val rect = Rect(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height)
    val decoder = try {
        openFd()?.use(::newRegionDecoder)
    } catch (ignored: IOException) {
        // Unsupported format, e.g. GIF or BMP.
        null
    } ?: return null
    return try {
        decoder.decodeRegion(rect, options)
    } finally {
        decoder.recycle()
    }
}

private fun newRegionDecoder(pfd: ParcelFileDescriptor): BitmapRegionDecoder? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BitmapRegionDecoder.newInstance(pfd)
    } else {
        @Suppress("DEPRECATION")
        BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false)
    }

private fun ceilDiv(value: Int, divisor: Int): Int = (value + divisor - 1) / divisor

private const val PIXEL_BUDGET_FACTOR = 4
private const val HALF_TURN_DEGREES = 180
