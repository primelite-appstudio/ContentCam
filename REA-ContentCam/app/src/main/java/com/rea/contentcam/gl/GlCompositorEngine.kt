package com.rea.contentcam.gl

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.rea.contentcam.model.CropOffsets
import com.rea.contentcam.model.DualLayout
import com.rea.contentcam.model.OutputMode
import com.rea.contentcam.model.PipInsetRect
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * OpenGL ES 3.0 compositor running on a dedicated background thread.
 *
 * Pipeline per incoming camera frame:
 * 1. Updates primary (and optional secondary) camera SurfaceTexture(s).
 * 2. Draws the selected layout (Single, PiP, Top/Bottom Split, Side-by-Side) ONCE into
 *    a 1920x1920 master FBO texture.
 * 3. Renders that composed FBO texture to:
 *    - Preview Surface (full 1:1 composition so crop frames are accurately aligned)
 *    - Portrait Encoder Surface (9:16 crop shifted by portraitHorizontalBias)
 *    - Landscape Encoder Surface (16:9 crop shifted by landscapeVerticalBias)
 *    - Optional Raw Camera 1 / Camera 2 Encoder Surfaces directly from OES textures
 */
class GlCompositorEngine(
    private val onStatsUpdate: (previewFps: Float, portraitFps: Float, landscapeFps: Float) -> Unit
) {
    private val glThread = HandlerThread("REA-GL-Compositor").apply { start() }
    private val glHandler = Handler(glThread.looper)

    private lateinit var eglCore: EglCore
    private lateinit var dummySurface: EGLSurface

    private var previewEglSurface: EGLSurface? = null
    private var previewWidth = 1080
    private var previewHeight = 1080

    private var portraitEglSurface: EGLSurface? = null
    private var portraitWidth = 1080
    private var portraitHeight = 1920

    private var landscapeEglSurface: EGLSurface? = null
    private var landscapeWidth = 1920
    private var landscapeHeight = 1080

    private var rawMainEglSurface: EGLSurface? = null
    private var rawSubEglSurface: EGLSurface? = null
    private var rawWidth = 1920
    private var rawHeight = 1080

    private var oesProgram = 0
    private var blitProgram = 0
    private lateinit var quadBuffer: FloatBuffer

    private var primaryOesTexId = 0
    private var secondaryOesTexId = 0
    var primarySurfaceTexture: SurfaceTexture? = null
        private set
    var secondarySurfaceTexture: SurfaceTexture? = null
        private set

    // Master FBO (1920x1920)
    private val fboSize = 1920
    private var fboId = 0
    private var fboTexId = 0

    private val primaryTexMatrix = FloatArray(16)
    private val secondaryTexMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val cropMatrix = FloatArray(16)

    // Live UI state read lock-free on GL thread
    @Volatile var isDualMode: Boolean = false
    @Volatile var dualLayout: DualLayout = DualLayout.PIP
    @Volatile var swapCameras: Boolean = false
    @Volatile var pipInset: PipInsetRect = PipInsetRect()
    @Volatile var cropOffsets: CropOffsets = CropOffsets()
    @Volatile var outputMode: OutputMode = OutputMode.BOTH
    @Volatile var primaryAspect: Float = 16f / 9f
    @Volatile var secondaryAspect: Float = 16f / 9f

    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    @Volatile private var recordingStartNs = 0L
    @Volatile private var totalPausedNs = 0L
    @Volatile private var pauseStartedNs = 0L

    private val primaryFrameAvailable = AtomicBoolean(false)
    private val secondaryFrameAvailable = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    // FPS tracking
    private var fpsWindowStartNs = SystemClock.elapsedRealtimeNanos()
    private var previewCount = 0
    private var portraitCount = 0
    private var landscapeCount = 0

    // Optional external timestamp callback so audio & video share exact timeline
    private val clockOffsetRef = AtomicReference<Long>(0L)

    fun initialize(onReady: (SurfaceTexture, SurfaceTexture) -> Unit) {
        glHandler.post {
            eglCore = EglCore()
            dummySurface = eglCore.createOffscreenSurface(1, 1)
            eglCore.makeCurrent(dummySurface)

            oesProgram = ShaderPrograms.compileProgram(
                ShaderPrograms.FULLSCREEN_VERTEX,
                ShaderPrograms.OES_FRAGMENT
            )
            blitProgram = ShaderPrograms.compileProgram(
                ShaderPrograms.FULLSCREEN_VERTEX,
                ShaderPrograms.TEXTURE_2D_FRAGMENT
            )
            quadBuffer = ShaderPrograms.createQuadBuffer()

            primaryOesTexId = ShaderPrograms.createExternalOesTexture()
            secondaryOesTexId = ShaderPrograms.createExternalOesTexture()

            initMasterFbo()

            val pSt = SurfaceTexture(primaryOesTexId).apply {
                setOnFrameAvailableListener({
                    primaryFrameAvailable.set(true)
                    scheduleRender()
                }, glHandler)
            }
            val sSt = SurfaceTexture(secondaryOesTexId).apply {
                setOnFrameAvailableListener({
                    secondaryFrameAvailable.set(true)
                    if (isDualMode) scheduleRender()
                }, glHandler)
            }

            primarySurfaceTexture = pSt
            secondarySurfaceTexture = sSt
            onReady(pSt, sSt)
        }
    }

    private fun initMasterFbo() {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        fboId = fbos[0]
        fboTexId = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
            fboSize, fboSize, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, fboTexId, 0
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun setPreviewSurface(surface: Surface?, width: Int, height: Int) {
        glHandler.post {
            eglCore.makeCurrent(dummySurface)
            eglCore.destroySurface(previewEglSurface)
            previewEglSurface = surface?.let { eglCore.createWindowSurface(it) }
            previewWidth = width.coerceAtLeast(1)
            previewHeight = height.coerceAtLeast(1)
        }
    }

    fun configureEncoderSurfaces(
        portraitSurface: Surface?,
        portraitW: Int,
        portraitH: Int,
        landscapeSurface: Surface?,
        landscapeW: Int,
        landscapeH: Int,
        rawMainSurface: Surface? = null,
        rawSubSurface: Surface? = null,
        rawW: Int = 1920,
        rawH: Int = 1080
    ) {
        glHandler.post {
            eglCore.makeCurrent(dummySurface)
            eglCore.destroySurface(portraitEglSurface)
            eglCore.destroySurface(landscapeEglSurface)
            eglCore.destroySurface(rawMainEglSurface)
            eglCore.destroySurface(rawSubEglSurface)

            portraitWidth = portraitW
            portraitHeight = portraitH
            landscapeWidth = landscapeW
            landscapeHeight = landscapeH
            rawWidth = rawW
            rawHeight = rawH

            portraitEglSurface = portraitSurface?.let { eglCore.createWindowSurface(it) }
            landscapeEglSurface = landscapeSurface?.let { eglCore.createWindowSurface(it) }
            rawMainEglSurface = rawMainSurface?.let { eglCore.createWindowSurface(it) }
            rawSubEglSurface = rawSubSurface?.let { eglCore.createWindowSurface(it) }
        }
    }

    fun startRecordingSession(startElapsedRealtimeNs: Long) {
        recordingStartNs = startElapsedRealtimeNs
        totalPausedNs = 0L
        pauseStartedNs = 0L
        isPaused.set(false)
        isRecording.set(true)
    }

    fun setPaused(paused: Boolean) {
        val now = SystemClock.elapsedRealtimeNanos()
        if (paused && !isPaused.get()) {
            pauseStartedNs = now
            isPaused.set(true)
        } else if (!paused && isPaused.get()) {
            totalPausedNs += (now - pauseStartedNs).coerceAtLeast(0L)
            isPaused.set(false)
        }
    }

    fun stopRecordingSession() {
        isRecording.set(false)
        isPaused.set(false)
        glHandler.post {
            eglCore.makeCurrent(dummySurface)
            eglCore.destroySurface(portraitEglSurface)
            eglCore.destroySurface(landscapeEglSurface)
            eglCore.destroySurface(rawMainEglSurface)
            eglCore.destroySurface(rawSubEglSurface)
            portraitEglSurface = null
            landscapeEglSurface = null
            rawMainEglSurface = null
            rawSubEglSurface = null
        }
    }

    private fun scheduleRender() {
        if (released.get()) return
        renderFrame()
    }

    private fun renderFrame() {
        if (released.get()) return
        eglCore.makeCurrent(dummySurface)

        if (primaryFrameAvailable.getAndSet(false)) {
            primarySurfaceTexture?.updateTexImage()
            primarySurfaceTexture?.getTransformMatrix(primaryTexMatrix)
        }
        if (isDualMode && secondaryFrameAvailable.getAndSet(false)) {
            secondarySurfaceTexture?.updateTexImage()
            secondarySurfaceTexture?.getTransformMatrix(secondaryTexMatrix)
        }

        // 1. Compose active camera layout ONCE into the 1920x1920 master FBO
        composeIntoMasterFbo()

        // 2. Render full composition to the Preview Surface
        previewEglSurface?.let { pSurf ->
            eglCore.makeCurrent(pSurf)
            GLES30.glViewport(0, 0, previewWidth, previewHeight)
            GLES30.glClearColor(0.03f, 0.03f, 0.04f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            // Center-fit 1:1 master FBO inside preview surface
            val targetAspect = previewWidth.toFloat() / previewHeight.toFloat()
            computeAspectCropMatrix(cropMatrix, sourceAspect = 1f, targetAspect = targetAspect, biasX = 0f, biasY = 0f)
            drawTexture2D(fboTexId, identityMatrix, cropMatrix)
            eglCore.swapBuffers(pSurf)
            previewCount++
        }

        // 3. If actively recording & not paused, render twice from FBO into Portrait & Landscape encoders
        if (isRecording.get() && !isPaused.get()) {
            val ptsNs = (SystemClock.elapsedRealtimeNanos() - recordingStartNs - totalPausedNs)
                .coerceAtLeast(0L)

            if (outputMode == OutputMode.PORTRAIT_ONLY || outputMode == OutputMode.BOTH) {
                portraitEglSurface?.let { surf ->
                    eglCore.makeCurrent(surf)
                    GLES30.glViewport(0, 0, portraitWidth, portraitHeight)
                    val pAspect = portraitWidth.toFloat() / portraitHeight.toFloat()
                    computeAspectCropMatrix(
                        cropMatrix,
                        sourceAspect = 1f,
                        targetAspect = pAspect,
                        biasX = cropOffsets.portraitHorizontalBias,
                        biasY = 0f
                    )
                    drawTexture2D(fboTexId, identityMatrix, cropMatrix)
                    eglCore.setPresentationTime(surf, ptsNs)
                    eglCore.swapBuffers(surf)
                    portraitCount++
                }
            }

            if (outputMode == OutputMode.LANDSCAPE_ONLY || outputMode == OutputMode.BOTH) {
                landscapeEglSurface?.let { surf ->
                    eglCore.makeCurrent(surf)
                    GLES30.glViewport(0, 0, landscapeWidth, landscapeHeight)
                    val lAspect = landscapeWidth.toFloat() / landscapeHeight.toFloat()
                    computeAspectCropMatrix(
                        cropMatrix,
                        sourceAspect = 1f,
                        targetAspect = lAspect,
                        biasX = 0f,
                        biasY = cropOffsets.landscapeVerticalBias
                    )
                    drawTexture2D(fboTexId, identityMatrix, cropMatrix)
                    eglCore.setPresentationTime(surf, ptsNs)
                    eglCore.swapBuffers(surf)
                    landscapeCount++
                }
            }

            // Optional raw per-camera encoder outputs
            rawMainEglSurface?.let { surf ->
                eglCore.makeCurrent(surf)
                GLES30.glViewport(0, 0, rawWidth, rawHeight)
                computeAspectCropMatrix(cropMatrix, primaryAspect, rawWidth.toFloat() / rawHeight, 0f, 0f)
                drawOesTexture(primaryOesTexId, primaryTexMatrix, cropMatrix, isPip = false, 0f, 0f)
                eglCore.setPresentationTime(surf, ptsNs)
                eglCore.swapBuffers(surf)
            }
            rawSubEglSurface?.let { surf ->
                eglCore.makeCurrent(surf)
                GLES30.glViewport(0, 0, rawWidth, rawHeight)
                computeAspectCropMatrix(cropMatrix, secondaryAspect, rawWidth.toFloat() / rawHeight, 0f, 0f)
                drawOesTexture(secondaryOesTexId, secondaryTexMatrix, cropMatrix, isPip = false, 0f, 0f)
                eglCore.setPresentationTime(surf, ptsNs)
                eglCore.swapBuffers(surf)
            }
        }

        // Update telemetry once every 500ms
        val now = SystemClock.elapsedRealtimeNanos()
        val elapsedSec = (now - fpsWindowStartNs) / 1_000_000_000f
        if (elapsedSec >= 0.5f) {
            onStatsUpdate(
                previewCount / elapsedSec,
                portraitCount / elapsedSec,
                landscapeCount / elapsedSec
            )
            previewCount = 0
            portraitCount = 0
            landscapeCount = 0
            fpsWindowStartNs = now
        }
    }

    private fun composeIntoMasterFbo() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, fboSize, fboSize)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        val mainTex = if (swapCameras && isDualMode) secondaryOesTexId else primaryOesTexId
        val mainMat = if (swapCameras && isDualMode) secondaryTexMatrix else primaryTexMatrix
        val mainAspect = if (swapCameras && isDualMode) secondaryAspect else primaryAspect

        val subTex = if (swapCameras) primaryOesTexId else secondaryOesTexId
        val subMat = if (swapCameras) primaryTexMatrix else secondaryTexMatrix
        val subAspect = if (swapCameras) primaryAspect else secondaryAspect

        if (!isDualMode) {
            computeAspectCropMatrix(cropMatrix, mainAspect, 1f, 0f, 0f)
            drawOesTexture(mainTex, mainMat, cropMatrix, isPip = false, 0f, 0f)
        } else {
            when (dualLayout) {
                DualLayout.PIP -> {
                    computeAspectCropMatrix(cropMatrix, mainAspect, 1f, 0f, 0f)
                    drawOesTexture(mainTex, mainMat, cropMatrix, isPip = false, 0f, 0f)

                    val inset = pipInset.clamped()
                    val vx = (inset.x * fboSize).toInt()
                    // GL Y=0 is bottom
                    val vy = ((1f - inset.y - inset.height) * fboSize).toInt()
                    val vw = (inset.width * fboSize).toInt()
                    val vh = (inset.height * fboSize).toInt()
                    GLES30.glViewport(vx, vy, vw, vh)

                    computeAspectCropMatrix(cropMatrix, subAspect, vw.toFloat() / vh.toFloat(), 0f, 0f)
                    drawOesTexture(subTex, subMat, cropMatrix, isPip = true, vw.toFloat(), vh.toFloat())
                }

                DualLayout.TOP_BOTTOM_SPLIT -> {
                    val half = fboSize / 2
                    // Top half -> main
                    GLES30.glViewport(0, half, fboSize, half)
                    computeAspectCropMatrix(cropMatrix, mainAspect, 2f, 0f, 0f)
                    drawOesTexture(mainTex, mainMat, cropMatrix, isPip = false, 0f, 0f)
                    // Bottom half -> sub
                    GLES30.glViewport(0, 0, fboSize, half)
                    computeAspectCropMatrix(cropMatrix, subAspect, 2f, 0f, 0f)
                    drawOesTexture(subTex, subMat, cropMatrix, isPip = false, 0f, 0f)
                }

                DualLayout.SIDE_BY_SIDE -> {
                    val half = fboSize / 2
                    // Left half -> main
                    GLES30.glViewport(0, 0, half, fboSize)
                    computeAspectCropMatrix(cropMatrix, mainAspect, 0.5f, 0f, 0f)
                    drawOesTexture(mainTex, mainMat, cropMatrix, isPip = false, 0f, 0f)
                    // Right half -> sub
                    GLES30.glViewport(half, 0, half, fboSize)
                    computeAspectCropMatrix(cropMatrix, subAspect, 0.5f, 0f, 0f)
                    drawOesTexture(subTex, subMat, cropMatrix, isPip = false, 0f, 0f)
                }
            }
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /**
     * Builds a UV transform matrix that center-crops (aspect-fills) sourceAspect into targetAspect,
     * with biasX/biasY in [-1f..+1f] shifting the crop window along the excess axis.
     */
    private fun computeAspectCropMatrix(
        out: FloatArray,
        sourceAspect: Float,
        targetAspect: Float,
        biasX: Float,
        biasY: Float
    ) {
        Matrix.setIdentityM(out, 0)
        var scaleX = 1f
        var scaleY = 1f
        if (sourceAspect > targetAspect) {
            // Source is wider than target -> crop horizontally
            scaleX = targetAspect / sourceAspect
        } else if (sourceAspect < targetAspect) {
            // Source is taller than target -> crop vertically
            scaleY = sourceAspect / targetAspect
        }
        val tx = (1f - scaleX) * 0.5f * (1f + biasX.coerceIn(-1f, 1f))
        val ty = (1f - scaleY) * 0.5f * (1f + biasY.coerceIn(-1f, 1f))
        Matrix.translateM(out, 0, tx, ty, 0f)
        Matrix.scaleM(out, 0, scaleX, scaleY, 1f)
    }

    private fun drawOesTexture(
        texId: Int,
        texMat: FloatArray,
        cropMat: FloatArray,
        isPip: Boolean,
        pipW: Float,
        pipH: Float
    ) {
        GLES30.glUseProgram(oesProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)

        GLES30.glUniform1i(GLES30.glGetUniformLocation(oesProgram, "uTexture"), 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(oesProgram, "uTexMatrix"), 1, false, texMat, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(oesProgram, "uCropMatrix"), 1, false, cropMat, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(oesProgram, "uIsPip"), if (isPip) 1f else 0f)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(oesProgram, "uPipSizePx"), pipW, pipH)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(oesProgram, "uCornerRadiusPx"), 36f)

        drawQuad()
    }

    private fun drawTexture2D(texId: Int, texMat: FloatArray, cropMat: FloatArray) {
        GLES30.glUseProgram(blitProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)

        GLES30.glUniform1i(GLES30.glGetUniformLocation(blitProgram, "uTexture"), 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(blitProgram, "uTexMatrix"), 1, false, texMat, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(blitProgram, "uCropMatrix"), 1, false, cropMat, 0)

        drawQuad()
    }

    private fun drawQuad() {
        quadBuffer.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)

        quadBuffer.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    fun release() {
        if (released.getAndSet(true)) return
        glHandler.post {
            primarySurfaceTexture?.release()
            secondarySurfaceTexture?.release()
            eglCore.destroySurface(previewEglSurface)
            eglCore.destroySurface(portraitEglSurface)
            eglCore.destroySurface(landscapeEglSurface)
            eglCore.destroySurface(rawMainEglSurface)
            eglCore.destroySurface(rawSubEglSurface)
            eglCore.destroySurface(dummySurface)
            eglCore.release()
            glThread.quitSafely()
        }
    }
}
