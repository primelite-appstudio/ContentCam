package com.rea.contentcam.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.rea.contentcam.model.VideoCodecType
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Independent MediaCodec + MediaMuxer pair writing one MP4 track (video + shared AAC audio)
 * on a dedicated background HandlerThread.
 */
class VideoEncoderPipeline(
    val tag: String,
    val width: Int,
    val height: Int,
    fps: Int,
    bitrateBps: Int,
    codecType: VideoCodecType,
    outputFd: FileDescriptor,
    private val includeAudio: Boolean = true,
    private val onError: (String, Throwable) -> Unit
) : SharedAudioCapturer.AudioPacketListener {

    private val handlerThread = HandlerThread("REA-Enc-$tag").apply { start() }
    private val handler = Handler(handlerThread.looper)

    private val encoder: MediaCodec
    val inputSurface: Surface
    private val muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var videoFormatReady = false
    private var audioFormatReady = !includeAudio
    private var muxerStarted = false

    private val muxerLock = Any()
    private val stopped = AtomicBoolean(false)
    private var lastVideoPtsUs = -1L

    val encodedFrames = AtomicLong(0L)
    val droppedFrames = AtomicLong(0L)

    init {
        val format = MediaFormat.createVideoFormat(codecType.mimeType, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
        }

        encoder = MediaCodec.createEncoderByType(codecType.mimeType)
        encoder.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

            override fun onOutputBufferAvailable(
                codec: MediaCodec,
                index: Int,
                info: MediaCodec.BufferInfo
            ) {
                if (stopped.get()) {
                    runCatching { codec.releaseOutputBuffer(index, false) }
                    return
                }
                val encodedData = codec.getOutputBuffer(index)
                if (encodedData != null && info.size > 0 &&
                    (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                ) {
                    synchronized(muxerLock) {
                        if (muxerStarted && videoTrackIndex >= 0) {
                            if (info.presentationTimeUs <= lastVideoPtsUs) {
                                // Drop non-monotonic frame rather than crashing MediaMuxer
                                droppedFrames.incrementAndGet()
                            } else {
                                lastVideoPtsUs = info.presentationTimeUs
                                encodedData.position(info.offset)
                                encodedData.limit(info.offset + info.size)
                                muxer.writeSampleData(videoTrackIndex, encodedData, info)
                                encodedFrames.incrementAndGet()
                            }
                        } else {
                            droppedFrames.incrementAndGet()
                        }
                    }
                }
                codec.releaseOutputBuffer(index, false)
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                onError(tag, e)
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                synchronized(muxerLock) {
                    if (videoTrackIndex < 0) {
                        videoTrackIndex = muxer.addTrack(format)
                        videoFormatReady = true
                        maybeStartMuxer()
                    }
                }
            }
        }, handler)

        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = encoder.createInputSurface()
        encoder.start()
    }

    override fun onAudioFormatChanged(format: MediaFormat) {
        if (!includeAudio) return
        synchronized(muxerLock) {
            if (audioTrackIndex < 0) {
                audioTrackIndex = muxer.addTrack(format)
                audioFormatReady = true
                maybeStartMuxer()
            }
        }
    }

    override fun onAudioPacket(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (!includeAudio || stopped.get()) return
        synchronized(muxerLock) {
            if (muxerStarted && audioTrackIndex >= 0) {
                muxer.writeSampleData(audioTrackIndex, data, info)
            }
        }
    }

    private fun maybeStartMuxer() {
        if (!muxerStarted && videoFormatReady && audioFormatReady) {
            muxer.start()
            muxerStarted = true
        }
    }

    fun stopAndRelease() {
        if (stopped.getAndSet(true)) return
        runCatching { encoder.signalEndOfInputStream() }
        Thread.sleep(80)
        synchronized(muxerLock) {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
            muxerStarted = false
        }
        handlerThread.quitSafely()
    }
}
