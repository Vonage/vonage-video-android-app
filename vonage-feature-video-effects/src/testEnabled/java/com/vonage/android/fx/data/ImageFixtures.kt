package com.vonage.android.fx.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Top half red, bottom half blue, so tests can tell whether an image was rotated.
internal object ImageFixtures {

    val photo48Mp: File by lazy { jpeg(width = 8000, height = 6000) }
    val panorama: File by lazy { jpeg(width = 20000, height = 1500) }
    val photo48MpRotated90: File by lazy {
        photo48Mp.copyTo(tempFile(".jpg"), overwrite = true).also { file ->
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
        }
    }

    // BitmapRegionDecoder rejects BMP, so this exercises the whole-image fallback.
    val panoramaBmp: File by lazy { rle8Bmp(width = 20000, height = 1500) }

    private fun jpeg(width: Int, height: Int): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        Canvas(bitmap).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, width.toFloat(), height / 2f, Paint().apply { color = Color.RED })
        }
        val file = tempFile(".jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        return file
    }

    private fun rle8Bmp(width: Int, height: Int): File {
        val pixels = ByteArrayOutputStream()
        repeat(height) {
            var remaining = width
            while (remaining > 0) {
                val run = minOf(remaining, 255)
                pixels.write(run)
                pixels.write(0)
                remaining -= run
            }
            pixels.write(0)
            pixels.write(0)
        }
        pixels.write(0)
        pixels.write(1)
        val data = pixels.toByteArray()

        val palette = intArrayOf(0x000000FF.toInt())
        val headerSize = 14 + 40 + palette.size * 4
        val header = ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('B'.code.toByte()).put('M'.code.toByte())
            putInt(headerSize + data.size)
            putInt(0)
            putInt(headerSize)
            putInt(40)
            putInt(width)
            putInt(height)
            putShort(1)
            putShort(8)
            putInt(1) // BI_RLE8
            putInt(data.size)
            putInt(2835)
            putInt(2835)
            putInt(palette.size)
            putInt(0)
            palette.forEach { putInt(it) }
        }
        return tempFile(".bmp").apply { writeBytes(header.array() + data) }
    }

    private fun tempFile(suffix: String): File = File.createTempFile("fixture", suffix).apply { deleteOnExit() }
}
