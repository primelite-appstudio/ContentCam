package com.rea.contentcam.model

import android.net.Uri

enum class CameraMode(val label: String) {
    SINGLE_BACK("Back"),
    SINGLE_FRONT("Front"),
    DUAL_FRONT_BACK("Front + Back"),
    DUAL_BACK_ULTRAWIDE("Main + UW")
}

enum class DualLayout(val label: String) {
    PIP("PiP"),
    TOP_BOTTOM_SPLIT("Top / Bottom"),
    SIDE_BY_SIDE("Side by Side")
}

enum class OutputMode(val label: String) {
    PORTRAIT_ONLY("9:16 Portrait"),
    LANDSCAPE_ONLY("16:9 Landscape"),
    BOTH("Both 9:16 + 16:9")
}

enum class VideoCodecType(val mimeType: String, val label: String) {
    H264("video/avc", "H.264"),
    HEVC("video/hevc", "HEVC")
}

enum class RecordingProfileTier(
    val label: String,
    val shortCode: String,
    val widthLandscape: Int,
    val heightLandscape: Int,
    val fps: Int,
    val bitrateBps: Int,
    val allowsDualCamera: Boolean,
    val allowsDualOutput: Boolean
) {
    UHD_4K30_SINGLE(
        label = "4K 30fps (Single Cam + Single Output)",
        shortCode = "4K30",
        widthLandscape = 3840,
        heightLandscape = 2160,
        fps = 30,
        bitrateBps = 38_000_000,
        allowsDualCamera = false,
        allowsDualOutput = false
    ),
    FHD_1080P30_DUAL_DUAL(
        label = "1080p30 Dual-Cam + Dual-Output",
        shortCode = "1080p30",
        widthLandscape = 1920,
        heightLandscape = 1080,
        fps = 30,
        bitrateBps = 14_000_000,
        allowsDualCamera = true,
        allowsDualOutput = true
    ),
    HD_720P30_DUAL_DUAL(
        label = "720p30 Dual-Cam + Dual-Output",
        shortCode = "720p30",
        widthLandscape = 1280,
        heightLandscape = 720,
        fps = 30,
        bitrateBps = 8_000_000,
        allowsDualCamera = true,
        allowsDualOutput = true
    ),
    FHD_1080P30_SINGLE_DUAL(
        label = "1080p30 Single-Cam + Dual-Output",
        shortCode = "1080p30-1C",
        widthLandscape = 1920,
        heightLandscape = 1080,
        fps = 30,
        bitrateBps = 14_000_000,
        allowsDualCamera = false,
        allowsDualOutput = true
    ),
    FHD_1080P30_SINGLE_SINGLE(
        label = "1080p30 Single-Cam + Single-Output",
        shortCode = "1080p30-Min",
        widthLandscape = 1920,
        heightLandscape = 1080,
        fps = 30,
        bitrateBps = 12_000_000,
        allowsDualCamera = false,
        allowsDualOutput = false
    )
}

/**
 * Normalized PiP inset bounds in [0f..1f] relative to the 1:1 master GL composition canvas.
 */
data class PipInsetRect(
    val x: Float = 0.60f,
    val y: Float = 0.06f,
    val width: Float = 0.34f,
    val height: Float = 0.34f
) {
    fun clamped(): PipInsetRect {
        val w = width.coerceIn(0.18f, 0.55f)
        val h = height.coerceIn(0.18f, 0.55f)
        return PipInsetRect(
            x = x.coerceIn(0.02f, 0.98f - w),
            y = y.coerceIn(0.02f, 0.98f - h),
            width = w,
            height = h
        )
    }
}

/**
 * Live framing offsets applied inside the GL compositor:
 * - portraitHorizontalBias: -1f (far left) .. 0f (center) .. +1f (far right)
 * - landscapeVerticalBias: -1f (top) .. 0f (center) .. +1f (bottom)
 */
data class CropOffsets(
    val portraitHorizontalBias: Float = 0f,
    val landscapeVerticalBias: Float = 0f
)

enum class RecordingState {
    IDLE,
    COUNTDOWN,
    RECORDING,
    PAUSED,
    FINALIZING
}

enum class AudioSourceType {
    BUILT_IN_MIC,
    WIRED_HEADSET,
    BLUETOOTH
}

data class AudioDeviceOption(
    val id: Int?,
    val label: String,
    val type: AudioSourceType
)

enum class ThermalTier(val label: String) {
    NOMINAL("Nominal"),
    LIGHT("Warm"),
    MODERATE("Hot - Throttling Guard"),
    SEVERE("Severe - Step Down"),
    CRITICAL("Critical")
}

data class DeviceCapabilities(
    val supportsConcurrentFrontBack: Boolean = false,
    val supportsConcurrentBackUltrawide: Boolean = false,
    val backMainCameraId: String = "0",
    val frontCameraId: String = "1",
    val ultrawideCameraId: String? = null,
    val concurrentNotice: String? = null
)

data class DebugStats(
    val previewFps: Float = 0f,
    val portraitFps: Float = 0f,
    val landscapeFps: Float = 0f,
    val droppedFramesPortrait: Long = 0L,
    val droppedFramesLandscape: Long = 0L,
    val activeTier: RecordingProfileTier = RecordingProfileTier.FHD_1080P30_DUAL_DUAL,
    val thermalTier: ThermalTier = ThermalTier.NOMINAL,
    val avDriftMs: Long = 0L
)

data class GalleryVideoItem(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long
)

data class GalleryPairGroup(
    val timestampKey: String,
    val formattedDate: String,
    val portrait: GalleryVideoItem? = null,
    val landscape: GalleryVideoItem? = null,
    val rawStreams: List<GalleryVideoItem> = emptyList()
)
