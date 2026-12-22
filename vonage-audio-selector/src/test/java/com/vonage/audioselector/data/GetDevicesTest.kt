package com.vonage.audioselector.data

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import com.vonage.audioselector.AudioDeviceSelector.AudioDevice
import com.vonage.audioselector.AudioDeviceSelector.AudioDeviceType
import com.vonage.audioselector.data.bluetooth.VeraBluetoothManager
import com.vonage.audioselector.data.bluetooth.VeraBluetoothManager.BluetoothState
import com.vonage.audioselector.data.bluetooth.VeraBluetoothManager.WiredState
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments.of
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

internal class GetDevicesTest {

    private val context: Context = mockk(relaxed = true)
    private val bluetoothManager: VeraBluetoothManager = mockk()
    private val audioManager: AudioManager = mockk(relaxed = true)
    private val sut = GetDevices(
        context = context,
        bluetoothManager = bluetoothManager,
        audioManager = audioManager,
    )

    @ParameterizedTest
    @MethodSource("deviceConditions")
    fun `should return device list`(
        bluetoothState: BluetoothState,
        wiredState: WiredState,
        hasEarpiece: Boolean,
        expectedDeviceList: List<AudioDevice>,
    ) {
        every { bluetoothManager.bluetoothState } returns bluetoothState
        every { bluetoothManager.wiredState } returns wiredState
        every { bluetoothManager.connectedDeviceName } returns null
        every { context.packageManager } returns mockk<PackageManager> {
            every { hasSystemFeature(PackageManager.FEATURE_TELEPHONY) } returns hasEarpiece
            every { hasSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT) } returns false
        }

        val devices = sut.invoke()

        assertEquals(
            expectedDeviceList,
            devices,
        )
    }

    @Test
    fun `should include connected bluetooth device name`() {
        every { bluetoothManager.bluetoothState } returns BluetoothState.Connected
        every { bluetoothManager.wiredState } returns WiredState.UnPlugged
        every { bluetoothManager.connectedDeviceName } returns "AirPods Pro"
        every { context.packageManager } returns mockk<PackageManager> {
            every { hasSystemFeature(PackageManager.FEATURE_TELEPHONY) } returns true
            every { hasSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT) } returns false
        }

        val devices = sut.invoke()

        assertEquals(
            AudioDevice(id = 1, type = AudioDeviceType.BLUETOOTH, name = "AirPods Pro"),
            devices.first(),
        )
    }

    companion object {
        @JvmStatic
        fun deviceConditions() = listOf(
            // bluetooth connected, wired unplugged and earpiece
            of(
                BluetoothState.Connected, WiredState.UnPlugged, true, listOf(
                    AudioDevice(id = 1, type = AudioDeviceType.BLUETOOTH),
                    AudioDevice(id = 3, type = AudioDeviceType.SPEAKER),
                    AudioDevice(id = 4, type = AudioDeviceType.EARPIECE),
                )
            ),
            // bluetooth disconnected, wired unplugged and earpiece
            of(
                BluetoothState.Disconnected, WiredState.UnPlugged, true, listOf(
                    AudioDevice(id = 3, type = AudioDeviceType.SPEAKER),
                    AudioDevice(id = 4, type = AudioDeviceType.EARPIECE),
                )
            ),
            // bluetooth connected, wired plugged — earpiece suppressed by wired headset
            of(
                BluetoothState.Connected, WiredState.Plugged, true, listOf(
                    AudioDevice(id = 1, type = AudioDeviceType.BLUETOOTH),
                    AudioDevice(id = 2, type = AudioDeviceType.WIRED_HEADSET),
                    AudioDevice(id = 3, type = AudioDeviceType.SPEAKER),
                )
            ),
            // bluetooth disconnected, wired plugged — earpiece suppressed by wired headset
            of(
                BluetoothState.Disconnected, WiredState.Plugged, true, listOf(
                    AudioDevice(id = 2, type = AudioDeviceType.WIRED_HEADSET),
                    AudioDevice(id = 3, type = AudioDeviceType.SPEAKER),
                )
            ),
        )
    }
}
