package com.vonage.android.fx.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.vonage.android.kotlin.model.CaptureResolution
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DefaultUserBackgroundRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val contentResolver = mockk<ContentResolver>()
    private val context = mockk<Context>()
    private val uri = mockk<Uri>()
    private val resolverThreads = mutableListOf<String>()
    private val backgroundsDir get() = File(tempFolder.root, "user_backgrounds")

    @Before
    fun setUp() {
        every { context.filesDir } returns tempFolder.root
        every { context.contentResolver } returns contentResolver
        every { contentResolver.openInputStream(uri) } answers {
            resolverThreads += Thread.currentThread().name
            ImageFixtures.photo48Mp.inputStream()
        }
        every { contentResolver.openFileDescriptor(uri, "r") } answers {
            resolverThreads += Thread.currentThread().name
            ParcelFileDescriptor.open(ImageFixtures.photo48Mp, ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }

    @Test
    fun given_a_48MP_image_WHEN_saving_THEN_it_is_decoded_on_the_injected_dispatcher_at_the_target_size() = runTest {
        Executors.newSingleThreadExecutor { Thread(it, DECODE_THREAD) }.asCoroutineDispatcher().use { dispatcher ->
            val sut = DefaultUserBackgroundRepository(context, dispatcher)

            val result = sut.saveBackground(uri, CaptureResolution.HIGH_1080P)

            assertNotNull(result)
            // Bounds and EXIF streams, then the region decoder's file descriptor.
            assertEquals(List(3) { DECODE_THREAD }, resolverThreads)
            val saved = backgroundsDir.listFiles().orEmpty().single()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(saved.absolutePath, bounds)
            assertEquals(1080, bounds.outWidth)
            assertEquals(1920, bounds.outHeight)
        }
    }

    @Test
    fun given_undecodable_bytes_WHEN_saving_THEN_nothing_is_saved() = runTest {
        every { contentResolver.openInputStream(uri) } answers { ByteArrayInputStream(byteArrayOf(1)) }
        val sut = DefaultUserBackgroundRepository(context)

        val result = sut.saveBackground(uri, CaptureResolution.HIGH)

        assertNull(result)
        assertTrue(backgroundsDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun given_the_maximum_number_of_backgrounds_WHEN_saving_THEN_the_image_is_not_read() = runTest {
        backgroundsDir.mkdirs()
        repeat(UserBackgroundRepository.MAX_USER_BACKGROUNDS) { File(backgroundsDir, "user_bg_$it.jpg").createNewFile() }
        val sut = DefaultUserBackgroundRepository(context)

        val result = sut.saveBackground(uri, CaptureResolution.HIGH)

        assertNull(result)
        assertEquals(UserBackgroundRepository.MAX_USER_BACKGROUNDS, backgroundsDir.listFiles().orEmpty().size)
        verify(exactly = 0) { contentResolver.openInputStream(uri) }
    }

    private companion object {
        const val DECODE_THREAD = "decode-thread"
    }
}
