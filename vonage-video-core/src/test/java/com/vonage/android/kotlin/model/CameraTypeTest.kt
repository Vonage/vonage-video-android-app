package com.vonage.android.kotlin.model

import com.vonage.android.kotlin.sdk.VonageCameraFacing
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CameraTypeTest {

    @Test
    fun `should map camera types to SDK camera facing`() {
        assertEquals(VonageCameraFacing.BACK, CameraType.BACK.toVonageCameraFacing())
        assertEquals(VonageCameraFacing.FRONT, CameraType.FRONT.toVonageCameraFacing())
        assertEquals(VonageCameraFacing.FRONT, CameraType.UNKNOWN.toVonageCameraFacing())
    }

    @Test
    fun `should map SDK camera facing to camera types`() {
        assertEquals(CameraType.BACK, VonageCameraFacing.BACK.toCameraType())
        assertEquals(CameraType.FRONT, VonageCameraFacing.FRONT.toCameraType())
    }
}
