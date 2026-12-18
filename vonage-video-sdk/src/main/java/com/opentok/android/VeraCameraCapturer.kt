package com.opentok.android

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import com.vonage.android.kotlin.sdk.VonageCameraFacing

/**
 * Camera capturer wrapping [Camera2VideoCapturer] that starts on the camera facing
 * [initialFacing].
 *
 * The SDK always opens the first front-facing camera. When the requested camera is a
 * different one, it is applied with [swapCamera] once the first capture session is
 * configured, because the SDK offers no way to choose the camera before it opens.
 *
 * It also stops the SDK from reopening the camera after [destroy]. [swapCamera] closes
 * the camera and leaves a continuation in `executeAfterClosed` that calls [startCapture]
 * again. If the publisher is destroyed during that close, the continuation still runs
 * once the camera reports closed. It reopens the camera with no camera thread, and the
 * next `onConfigured` crashes in `setCameraTorch` because `cameraThreadHandler` is null.
 */
internal class VeraCameraCapturer(
    context: Context,
    resolution: Publisher.CameraCaptureResolution,
    frameRate: Publisher.CameraCaptureFrameRate,
    initialFacing: VonageCameraFacing,
) : Camera2VideoCapturer(context, resolution, frameRate) {

    @Volatile
    private var destroyed = false

    init {
        val target = findCameraIndex(context, initialFacing)
        if (target != null && target != cameraIndex) {
            super.executeAfterCameraSessionConfigured = Runnable {
                super.swapCamera(target)
            }
        }
    }

    @Synchronized
    override fun startCapture(): Int {
        if (destroyed) return 0
        return super.startCapture()
    }

    @Synchronized
    override fun destroy() {
        destroyed = true
        executeAfterClosed = null
        executeAfterCameraOpened = null
        executeAfterCameraSessionConfigured = null
        super.destroy()
    }

    /**
     * Returns the position in [CameraManager.getCameraIdList] (the index the SDK uses) of
     * the first color camera facing [facing], or null when there is none.
     */
    private fun findCameraIndex(context: Context, facing: VonageCameraFacing): Int? {
        val lensFacing = when (facing) {
            VonageCameraFacing.FRONT -> CameraCharacteristics.LENS_FACING_FRONT
            VonageCameraFacing.BACK -> CameraCharacteristics.LENS_FACING_BACK
        }
        val manager = context.getSystemService(CameraManager::class.java) ?: return null
        return runCatching {
            manager.cameraIdList.indexOfFirst { id ->
                val characteristics = manager.getCameraCharacteristics(id)
                val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                characteristics.get(CameraCharacteristics.LENS_FACING) == lensFacing &&
                    capabilities?.contains(
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE,
                    ) == true
            }
        }.getOrNull()?.takeIf { it >= 0 }
    }
}
