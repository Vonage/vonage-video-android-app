package com.vonage.android.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.view.Window
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import com.vonage.android.di.DefaultDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

class ImageProcessor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) {

    private val scope = CoroutineScope(dispatcher)

    /**
     * Decodes the image at [uri] on the injected dispatcher, subsampled so its longest side is at
     * most [MAX_ATTACHMENT_DIMENSION_PX]. The full-resolution bitmap is never allocated.
     */
    suspend fun extractImageFromUri(uri: Uri): Result<ImageBitmap> = withContext(dispatcher) {
        runCatching {
            val bitmap = decodeSampledBitmap(uri, MAX_ATTACHMENT_DIMENSION_PX)
                ?: error("Unknown error while extracting image from URI $uri")
            bitmap.asImageBitmap()
        }
    }

    suspend fun extractImageFromWindow(window: Window): Result<ImageBitmap> =
        runCatching {
            val view = window.decorView
            view.isDrawingCacheEnabled = true
            val bitmap = Bitmap.createBitmap(view.drawingCache)
            view.isDrawingCacheEnabled = false
            return Result.success(bitmap.asImageBitmap())
        }

    suspend fun encodeImageToBase64(imageBitmap: ImageBitmap?): String =
        scope.async { imageBitmap.toBase64() }.await()

    private fun decodeSampledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri) ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSizeToFit(bounds.outWidth, bounds.outHeight, maxDimension)
        }
        // Content streams cannot be rewound, so the pixel pass reopens the URI.
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun ImageBitmap?.toBase64(): String {
        this?.let { imageBitmap ->
            val outputStream = ByteArrayOutputStream()
            imageBitmap.asAndroidBitmap()
                .scale(width / 2, height / 2, false)
                .compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, outputStream)
            return Base64.encodeToString(outputStream.toByteArray(), Base64.DEFAULT)
        }
        return ""
    }

    private companion object {
        const val PNG_QUALITY = 100

        // Keeps FHD+ screenshots (up to 2400 px tall) at native size while a 48 MP photo
        // (8000x6000) decodes at 2000x1500 (~12 MB) instead of ~192 MB.
        const val MAX_ATTACHMENT_DIMENSION_PX = 2560
    }
}

/**
 * Returns the smallest power-of-two [BitmapFactory.Options.inSampleSize] that decodes a
 * [width] × [height] image with its longest side at most [maxDimension].
 */
internal fun calculateInSampleSizeToFit(width: Int, height: Int, maxDimension: Int): Int {
    val longestSide = maxOf(width, height)
    var sampleSize = 1
    // Decoders round partial blocks up, so compare against the ceiling of the sampled size.
    while ((longestSide + sampleSize - 1) / sampleSize > maxDimension) {
        sampleSize *= 2
    }
    return sampleSize
}