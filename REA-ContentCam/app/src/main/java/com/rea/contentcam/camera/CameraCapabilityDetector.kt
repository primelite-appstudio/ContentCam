package com.rea.contentcam.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.SizeF
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import com.rea.contentcam.model.DeviceCapabilities

/**
 * Queries both CameraX 1.3+ concurrentCameraInfos and Camera2 CameraManager.concurrentCameraIds
 * to determine whether Front+Back and Back Main+Ultrawide simultaneous streams are exposed
 * to third-party apps on the Xiaomi Mi 11i (Snapdragon 888 / MIUI HAL).
 */
object CameraCapabilityDetector {

    @OptIn(ExperimentalCamera2Interop::class)
    fun detect(context: Context, provider: ProcessCameraProvider): DeviceCapabilities {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val concurrentIdSets: Set<Set<String>> = runCatching {
            cameraManager.concurrentCameraIds
        }.getOrDefault(emptySet())

        var backMainId = "0"
        var frontId = "1"
        var ultrawideId: String? = null
        var widestFov = 0f

        for (id in cameraManager.cameraIdList) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                frontId = id
            } else if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val sensorSize: SizeF? = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                if (focalLengths != null && focalLengths.isNotEmpty() && sensorSize != null && sensorSize.width > 0f) {
                    val fov = (2.0 * kotlin.math.atan((sensorSize.width / (2.0 * focalLengths[0])))).toFloat()
                    if (fov > widestFov) {
                        widestFov = fov
                        if (id != backMainId && focalLengths[0] < 3.0f) {
                            ultrawideId = id
                        }
                    }
                }
            }
        }

        // Check CameraX concurrent pairs first
        var supportsFrontBack = false
        var supportsBackUw = false

        for (pair in provider.availableConcurrentCameraInfos) {
            val ids = pair.map { Camera2CameraInfo.from(it).cameraId }.toSet()
            val facings = pair.mapNotNull {
                Camera2CameraInfo.from(it)
                    .getCameraCharacteristic(CameraCharacteristics.LENS_FACING)
            }
            if (facings.contains(CameraCharacteristics.LENS_FACING_FRONT) &&
                facings.contains(CameraCharacteristics.LENS_FACING_BACK)
            ) {
                supportsFrontBack = true
            }
            if (ultrawideId != null && ids.contains(backMainId) && ids.contains(ultrawideId)) {
                supportsBackUw = true
            }
        }

        // Cross-check raw Camera2 concurrent IDs in case CameraX filters logical/physical pairs
        if (!supportsFrontBack) {
            supportsFrontBack = concurrentIdSets.any { set ->
                set.contains(backMainId) && set.contains(frontId)
            }
        }
        if (!supportsBackUw && ultrawideId != null) {
            supportsBackUw = concurrentIdSets.any { set ->
                set.contains(backMainId) && set.contains(ultrawideId)
            }
        }

        val notice = when {
            !supportsFrontBack && !supportsBackUw ->
                "This MIUI firmware does not expose concurrent camera streams to third-party apps. Switched to single-camera mode with fast 1-tap lens flip."
            !supportsBackUw && ultrawideId != null ->
                "Front + Back concurrent capture is supported. Back Main + Ultrawide concurrent capture is restricted by this device's Camera2 HAL."
            else -> null
        }

        return DeviceCapabilities(
            supportsConcurrentFrontBack = supportsFrontBack,
            supportsConcurrentBackUltrawide = supportsBackUw,
            backMainCameraId = backMainId,
            frontCameraId = frontId,
            ultrawideCameraId = ultrawideId,
            concurrentNotice = notice
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun selectorForCameraId(cameraId: String): CameraSelector {
        return CameraSelector.Builder()
            .addCameraFilter { infos ->
                infos.filter { Camera2CameraInfo.from(it).cameraId == cameraId }
            }
            .build()
    }
}
