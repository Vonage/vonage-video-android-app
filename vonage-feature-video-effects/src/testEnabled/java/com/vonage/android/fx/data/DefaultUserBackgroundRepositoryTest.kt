package com.vonage.android.fx.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.vonage.android.kotlin.model.CaptureResolution
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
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
    private val streamThreads = mutableListOf<String>()

    @Before
    fun setUp() {
        every { context.filesDir } returns tempFolder.root
        every { context.contentResolver } returns contentResolver
        every { contentResolver.openInputStream(uri) } answers {
            streamThreads += Thread.currentThread().name
            ImageFixtures.photo48Mp.inputStream()
        }
    }

    @Test
    fun given_a_48MP_image_WHEN_saving_THEN_it_is_decoded_on_the_injected_dispatcher_at_the_target_size() = runTest {
        Executors.newSingleThreadExecutor { Thread(it, DECODE_THREAD) }.asCoroutineDispatcher().use { dispatcher ->
            val sut = DefaultUserBackgroundRepository(context, dispatcher)

            val result = sut.saveBackground(uri, CaptureResolution.HIGH_1080P)

            assertNotNull(result)
            // Bounds, EXIF and region passes.
            assertEquals(List(3) { DECODE_THREAD }, streamThreads)
            val saved = File(tempFolder.root, "user_backgrounds").listFiles().orEmpty().single()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(saved.absolutePath, bounds)
            assertEquals(1080, bounds.outWidth)
            assertEquals(1920, bounds.outHeight)
        }
    }

    private companion object {
        const val DECODE_THREAD = "decode-thread"
    }
}
