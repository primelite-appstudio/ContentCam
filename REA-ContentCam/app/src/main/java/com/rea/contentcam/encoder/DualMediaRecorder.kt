package com.rea.contentcam.encoder

import android.content.ContentValues
import android.content.Context
import android.media.AudioDeviceInfo
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import com.rea.contentcam.gl.GlCompositorEngine
import com.rea.contentcam.model.OutputMode
import com.rea.contentcam.model.RecordingProfileTier
import com.rea.contentcam.model.VideoCodecType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Coordinates MediaStore Scoped Storage entries in Movies/REA ContentCam,
 * two simultaneous VideoEncoderPipelines (portrait + landscape), optional raw camera
 * encoders, and one SharedAudioCapturer locked to a common monotonic timestamp origin.
 */
class DualMediaRecorder(
    private val context: Context,
    private val glCompositor: GlCompositorEngine
) {
    data class ActiveMediaEntry(
        val uri: Uri,
        val pfd: ParcelFileDescriptor
    )

    private var portraitPipeline: VideoEncoderPipeline? = null
    private var landscapePipeline: VideoEncoderPipeline? = null
    private var rawMainPipeline: VideoEncoderPipeline? = null
    private var rawSubPipeline: VideoEncoderPipeline? = null

    private var audioCapturer: SharedAudioCapturer? = null
    private val pendingEntries = mutableListOf<ActiveMediaEntry>()

    fun startRecording(
        outputMode: OutputMode,
        tier: RecordingProfileTier,
        codecType: VideoCodecType,
        saveRawStreams: Boolean,
        isDualCamera: Boolean,
        preferredAudioDevice: AudioDeviceInfo?,
        onEncoderFailure: (String, Throwable) -> Unit
    ) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val startNs = SystemClock.elapsedRealtimeNanos()
        val audio = SharedAudioCapturer().also { audioCapturer = it }

        val portraitW = tier.heightLandscape // 1080 or 720 or 2160
        val portraitH = tier.widthLandscape  // 1920 or 1280 or 3840
        val landscapeW = tier.widthLandscape
        val landscapeH = tier.heightLandscape

        if (outputMode == OutputMode.PORTRAIT_ONLY || outputMode == OutputMode.BOTH) {
            val entry = createMediaStoreVideo("REA_${timestamp}_portrait.mp4")
            pendingEntries += entry
            portraitPipeline = VideoEncoderPipeline(
                tag = "Portrait",
                width = portraitW,
                height = portraitH,
                fps = tier.fps,
                bitrateBps = tier.bitrateBps,
                codecType = codecType,
                outputFd = entry.pfd.fileDescriptor,
                includeAudio = true,
                onError = onEncoderFailure
            ).also { audio.addListener(it) }
        }

        if (outputMode == OutputMode.LANDSCAPE_ONLY || outputMode == OutputMode.BOTH) {
            val entry = createMediaStoreVideo("REA_${timestamp}_landscape.mp4")
            pendingEntries += entry
            landscapePipeline = VideoEncoderPipeline(
                tag = "Landscape",
                width = landscapeW,
                height = landscapeH,
                fps = tier.fps,
                bitrateBps = tier.bitrateBps,
                codecType = codecType,
                outputFd = entry.pfd.fileDescriptor,
                includeAudio = true,
                onError = onEncoderFailure
            ).also { audio.addListener(it) }
        }

        if (saveRawStreams) {
            val rawEntry1 = createMediaStoreVideo("REA_${timestamp}_raw_main.mp4")
            pendingEntries += rawEntry1
            rawMainPipeline = VideoEncoderPipeline(
                tag = "RawMain",
                width = landscapeW,
                height = landscapeH,
                fps = tier.fps,
                bitrateBps = tier.bitrateBps,
                codecType = codecType,
                outputFd = rawEntry1.pfd.fileDescriptor,
                includeAudio = true,
                onError = onEncoderFailure
            ).also { audio.addListener(it) }

            if (isDualCamera) {
                val rawEntry2 = createMediaStoreVideo("REA_${timestamp}_raw_sub.mp4")
                pendingEntries += rawEntry2
                rawSubPipeline = VideoEncoderPipeline(
                    tag = "RawSub",
                    width = landscapeW,
                    height = landscapeH,
                    fps = tier.fps,
                    bitrateBps = tier.bitrateBps,
                    codecType = codecType,
                    outputFd = rawEntry2.pfd.fileDescriptor,
                    includeAudio = true,
                    onError = onEncoderFailure
                ).also { audio.addListener(it) }
            }
        }

        glCompositor.configureEncoderSurfaces(
            portraitSurface = portraitPipeline?.inputSurface,
            portraitW = portraitW,
            portraitH = portraitH,
            landscapeSurface = landscapePipeline?.inputSurface,
            landscapeW = landscapeW,
            landscapeH = landscapeH,
            rawMainSurface = rawMainPipeline?.inputSurface,
            rawSubSurface = rawSubPipeline?.inputSurface,
            rawW = landscapeW,
            rawH = landscapeH
        )

        audio.start(startNs, preferredAudioDevice)
        glCompositor.startRecordingSession(startNs)
    }

    fun setPaused(paused: Boolean) {
        glCompositor.setPaused(paused)
        audioCapturer?.setPaused(paused)
    }

    fun setAudioDevice(device: AudioDeviceInfo?) {
        audioCapturer?.setPreferredDevice(device)
    }

    fun getDroppedFrameStats(): Pair<Long, Long> {
        return (portraitPipeline?.droppedFrames?.get() ?: 0L) to
            (landscapePipeline?.droppedFrames?.get() ?: 0L)
    }

    fun stopRecording(): List<Uri> {
        glCompositor.stopRecordingSession()
        audioCapturer?.stop()
        audioCapturer = null

        portraitPipeline?.stopAndRelease()
        landscapePipeline?.stopAndRelease()
        rawMainPipeline?.stopAndRelease()
        rawSubPipeline?.stopAndRelease()

        portraitPipeline = null
        landscapePipeline = null
        rawMainPipeline = null
        rawSubPipeline = null

        val completedUris = mutableListOf<Uri>()
        val resolver = context.contentResolver
        for (entry in pendingEntries) {
            runCatching { entry.pfd.close() }
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(entry.uri, values, null, null)
            completedUris += entry.uri
        }
        pendingEntries.clear()
        return completedUris
    }

    private fun createMediaStoreVideo(displayName: String): ActiveMediaEntry {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(
                MediaStore.Video.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_MOVIES}/REA ContentCam"
            )
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to create MediaStore entry for $displayName")
        val pfd = resolver.openFileDescriptor(uri, "rw")
            ?: throw IllegalStateException("Failed to open ParcelFileDescriptor for $uri")
        return ActiveMediaEntry(uri, pfd)
    }
}
