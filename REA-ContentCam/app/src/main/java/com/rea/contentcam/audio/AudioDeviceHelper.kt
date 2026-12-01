package com.rea.contentcam.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.rea.contentcam.model.AudioDeviceOption
import com.rea.contentcam.model.AudioSourceType

/**
 * Enumerates available audio input devices (Built-in Mic, Wired Headset, Bluetooth SCO/BLE)
 * for live selection in REA ContentCam.
 */
object AudioDeviceHelper {

    fun getAvailableInputs(context: Context): Pair<List<AudioDeviceOption>, Map<Int, AudioDeviceInfo>> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val options = mutableListOf<AudioDeviceOption>()
        val deviceMap = mutableMapOf<Int, AudioDeviceInfo>()

        options += AudioDeviceOption(
            id = null,
            label = "Built-in Mic (Camcorder)",
            type = AudioSourceType.BUILT_IN_MIC
        )

        for (dev in devices) {
            val isWired = dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
            val isBluetooth = dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)

            when {
                isWired -> {
                    deviceMap[dev.id] = dev
                    options += AudioDeviceOption(
                        id = dev.id,
                        label = "Wired: ${dev.productName}",
                        type = AudioSourceType.WIRED_HEADSET
                    )
                }

                isBluetooth -> {
                    deviceMap[dev.id] = dev
                    options += AudioDeviceOption(
                        id = dev.id,
                        label = "Bluetooth: ${dev.productName}",
                        type = AudioSourceType.BLUETOOTH
                    )
                }
            }
        }
        return options.distinctBy { it.label } to deviceMap
    }
}
