package com.rea.contentcam.encoder

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.SystemClock
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single shared AudioRecord + AAC-LC MediaCodec encoder feeding all active MediaMuxers
 * (Portrait, Landscape, and optional Raw streams) so A/V timestamps stay locked together.
 */
class SharedAudioCapturer(
    private val sampleRate: Int = 48_000,
    private val bitRate: Int = 192_000
) {
    interface AudioPacketListener {
        fun onAudioFormatChanged(format: MediaFormat)
        fun onAudioPacket(data: ByteBuffer, info: MediaCodec.BufferInfo)
    }

    private val listeners = CopyOnWriteArrayList<AudioPacketListener>()
    private var audioRecord: AudioRecord? = null
    private var audioEncoder: MediaCodec? = null
    private var captureThread: Thread? = null
    private var drainThread: Thread? = null

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    @Volatile private var startElapsedNs = 0L
    @Volatile private var totalPausedNs = 0L
    @Volatile private var pauseStartNs = 0L

    fun addListener(listener: AudioPacketListener) {
        listeners.add(listener)
    }

    fun clearListeners() {
        listeners.clear()
    }

    @SuppressLint("MissingPermission")
    fun start(startNs: Long, preferredDevice: AudioDeviceInfo?) {
        startElapsedNs = startNs
        totalPausedNs = 0L
        pauseStartNs = 0L
        paused.set(false)
        running.set(true)

        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            channelConfig,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            1
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBuf * 2)
        }

        audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.CAMCORDER,
            sampleRate,
            channelConfig,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        ).apply {
            if (preferredDevice != null) {
                setPreferredDevice(preferredDevice)
            }
            startRecording()
        }

        captureThread = Thread({ feedAudioLoop(minBuf) }, "REA-AudioRecord").apply { start() }
        drainThread = Thread({ drainAudioLoop() }, "REA-AudioAAC").apply { start() }
    }

    fun setPreferredDevice(device: AudioDeviceInfo?) {
        audioRecord?.setPreferredDevice(device)
    }

    fun setPaused(isPaused: Boolean) {
        val now = SystemClock.elapsedRealtimeNanos()
        if (isPaused && !paused.get()) {
            pauseStartNs = now
            paused.set(true)
        } else if (!isPaused && paused.get()) {
            totalPausedNs += (now - pauseStartNs).coerceAtLeast(0L)
            paused.set(false)
        }
    }

    private fun feedAudioLoop(bufferSize: Int) {
        val pcm = ByteArray(bufferSize)
        val rec = audioRecord ?: return
        val enc = audioEncoder ?: return

        while (running.get()) {
            val read = rec.read(pcm, 0, pcm.size)
            if (read <= 0 || paused.get()) continue

            val inIndex = enc.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                val inputBuf = enc.getInputBuffer(inIndex) ?: continue
                inputBuf.clear()
                val toWrite = read.coerceAtMost(inputBuf.remaining())
                inputBuf.put(pcm, 0, toWrite)
                val ptsUs = ((SystemClock.elapsedRealtimeNanos() - startElapsedNs - totalPausedNs) / 1000L)
                    .coerceAtLeast(0L)
                enc.queueInputBuffer(inIndex, 0, toWrite, ptsUs, 0)
            }
        }

        // Signal End-of-Stream cleanly
        val eosIndex = enc.dequeueInputBuffer(10_000)
        if (eosIndex >= 0) {
            val ptsUs = ((SystemClock.elapsedRealtimeNanos() - startElapsedNs - totalPausedNs) / 1000L)
                .coerceAtLeast(0L)
            enc.queueInputBuffer(eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
    }

    private fun drainAudioLoop() {
        val enc = audioEncoder ?: return
        val info = MediaCodec.BufferInfo()
        var lastPtsUs = -1L

        while (true) {
            val outIndex = enc.dequeueOutputBuffer(info, 10_000)
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val newFormat = enc.outputFormat
                listeners.forEach { it.onAudioFormatChanged(newFormat) }
            } else if (outIndex >= 0) {
                val encodedBuf = enc.getOutputBuffer(outIndex)
                if (encodedBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                    // Enforce strictly monotonic timestamps
                    if (info.presentationTimeUs <= lastPtsUs) {
                        info.presentationTimeUs = lastPtsUs + 1
                    }
                    lastPtsUs = info.presentationTimeUs

                    val copy = ByteBuffer.allocateDirect(info.size)
                    encodedBuf.position(info.offset)
                    encodedBuf.limit(info.offset + info.size)
                    copy.put(encodedBuf)
                    copy.flip()

                    val copyInfo = MediaCodec.BufferInfo().apply {
                        set(0, info.size, info.presentationTimeUs, info.flags)
                    }
                    listeners.forEach { it.onAudioPacket(copy.duplicate(), copyInfo) }
                }
                enc.releaseOutputBuffer(outIndex, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break
                }
            } else if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER && !running.get()) {
                // Keep waiting briefly for EOS
            }
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { captureThread?.join(1500) }
        runCatching { drainThread?.join(1500) }
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioRecord = null
        audioEncoder = null
        clearListeners()
    }
}
