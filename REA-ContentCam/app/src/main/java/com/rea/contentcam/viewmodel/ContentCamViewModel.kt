package com.rea.contentcam.viewmodel

import android.app.Application
import android.content.Intent
import android.media.AudioDeviceInfo
import android.net.Uri
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.rea.contentcam.audio.AudioDeviceHelper
import com.rea.contentcam.camera.CameraController
import com.rea.contentcam.encoder.DualMediaRecorder
import com.rea.contentcam.gallery.GalleryRepository
import com.rea.contentcam.gl.GlCompositorEngine
import com.rea.contentcam.miui.MiuiCompatibilityHelper
import com.rea.contentcam.model.AudioDeviceOption
import com.rea.contentcam.model.CameraMode
import com.rea.contentcam.model.CropOffsets
import com.rea.contentcam.model.DebugStats
import com.rea.contentcam.model.DeviceCapabilities
import com.rea.contentcam.model.DualLayout
import com.rea.contentcam.model.GalleryPairGroup
import com.rea.contentcam.model.OutputMode
import com.rea.contentcam.model.PipInsetRect
import com.rea.contentcam.model.RecordingProfileTier
import com.rea.contentcam.model.RecordingState
import com.rea.contentcam.model.ThermalTier
import com.rea.contentcam.model.VideoCodecType
import com.rea.contentcam.service.RecordingForegroundService
import com.rea.contentcam.thermal.ThermalMonitor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContentCamUiState(
    val cameraMode: CameraMode = CameraMode.DUAL_FRONT_BACK,
    val dualLayout: DualLayout = DualLayout.PIP,
    val swapCameras: Boolean = false,
    val outputMode: OutputMode = OutputMode.BOTH,
    val profileTier: RecordingProfileTier = RecordingProfileTier.FHD_1080P30_DUAL_DUAL,
    val codecType: VideoCodecType = VideoCodecType.H264,
    val saveRawStreams: Boolean = false,
    val recordingState: RecordingState = RecordingState.IDLE,
    val countdownSecRemaining: Int = 0,
    val timerDelaySec: Int = 0, // 0, 3, 5, 10
    val elapsedSec: Long = 0L,
    val torchEnabled: Boolean = false,
    val linearZoom: Float = 0f,
    val showGrid: Boolean = true,
    val showDebugOverlay: Boolean = false,
    val orientationLocked: Boolean = true,
    val pipInset: PipInsetRect = PipInsetRect(),
    val cropOffsets: CropOffsets = CropOffsets(),
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val audioOptions: List<AudioDeviceOption> = emptyList(),
    val selectedAudioId: Int? = null,
    val debugStats: DebugStats = DebugStats(),
    val bannerMessage: String? = null,
    val focusPointNormalized: Pair<Float, Float>? = null,
    val galleryPairs: List<GalleryPairGroup> = emptyList(),
    val isMiuiDevice: Boolean = false,
    val isBatteryOptimizationIgnored: Boolean = true,
    val showMiuiGuideDialog: Boolean = false
)

class ContentCamViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(ContentCamUiState())
    val uiState: StateFlow<ContentCamUiState> = _uiState.asStateFlow()

    private val cameraController = CameraController(application)
    private val thermalMonitor = ThermalMonitor(application)
    private val galleryRepository = GalleryRepository(application)

    private var audioDeviceMap: Map<Int, AudioDeviceInfo> = emptyMap()
    private var lastLifecycleOwner: LifecycleOwner? = null
    private var timerJob: Job? = null
    private var countdownJob: Job? = null

    val glCompositor = GlCompositorEngine { pFps, portFps, landFps ->
        val (dropP, dropL) = dualMediaRecorder.getDroppedFrameStats()
        _uiState.update { state ->
            state.copy(
                debugStats = state.debugStats.copy(
                    previewFps = pFps,
                    portraitFps = portFps,
                    landscapeFps = landFps,
                    droppedFramesPortrait = dropP,
                    droppedFramesLandscape = dropL,
                    activeTier = state.profileTier
                )
            )
        }
    }

    private val dualMediaRecorder = DualMediaRecorder(application, glCompositor)

    init {
        refreshAudioInputs()
        checkMiuiEnvironment()
        thermalMonitor.start { tier -> handleThermalChange(tier) }
        refreshGallery()
    }

    fun initializeCameraAndGl(lifecycleOwner: LifecycleOwner) {
        lastLifecycleOwner = lifecycleOwner
        glCompositor.initialize { _, _ ->
            cameraController.initProvider(
                onReady = { _, caps ->
                    val initialMode = if (caps.supportsConcurrentFrontBack) {
                        CameraMode.DUAL_FRONT_BACK
                    } else {
                        CameraMode.SINGLE_BACK
                    }
                    val initialTier = if (initialMode == CameraMode.SINGLE_BACK) {
                        RecordingProfileTier.FHD_1080P30_SINGLE_DUAL
                    } else {
                        RecordingProfileTier.FHD_1080P30_DUAL_DUAL
                    }
                    _uiState.update {
                        it.copy(
                            capabilities = caps,
                            cameraMode = initialMode,
                            profileTier = initialTier,
                            bannerMessage = caps.concurrentNotice
                        )
                    }
                    rebindCameras()
                },
                onError = { err ->
                    _uiState.update { it.copy(bannerMessage = "Camera initialization failed: ${err.message}") }
                }
            )
        }
    }

    fun onPreviewSurfaceReady(surface: Surface?, width: Int, height: Int) {
        glCompositor.setPreviewSurface(surface, width, height)
    }

    private fun rebindCameras() {
        val owner = lastLifecycleOwner ?: return
        val pSt = glCompositor.primarySurfaceTexture ?: return
        val sSt = glCompositor.secondarySurfaceTexture ?: return
        val state = _uiState.value

        glCompositor.isDualMode = state.cameraMode == CameraMode.DUAL_FRONT_BACK ||
            state.cameraMode == CameraMode.DUAL_BACK_ULTRAWIDE
        glCompositor.dualLayout = state.dualLayout
        glCompositor.swapCameras = state.swapCameras
        glCompositor.pipInset = state.pipInset
        glCompositor.cropOffsets = state.cropOffsets
        glCompositor.outputMode = state.outputMode

        cameraController.bindCameras(
            lifecycleOwner = owner,
            mode = state.cameraMode,
            tier = state.profileTier,
            capabilities = state.capabilities,
            primarySurfaceTexture = pSt,
            secondarySurfaceTexture = sSt,
            onBoundAspectRatios = { pAspect, sAspect ->
                glCompositor.primaryAspect = pAspect
                glCompositor.secondaryAspect = sAspect
            },
            onConcurrentFallbackNeeded = { reason ->
                stepDownFromConcurrentFailure(reason)
            }
        )
    }

    fun setCameraMode(mode: CameraMode) {
        if (_uiState.value.recordingState != RecordingState.IDLE) return
        val caps = _uiState.value.capabilities
        if (mode == CameraMode.DUAL_FRONT_BACK && !caps.supportsConcurrentFrontBack) {
            _uiState.update {
                it.copy(
                    cameraMode = CameraMode.SINGLE_BACK,
                    bannerMessage = "Concurrent Front + Back is unavailable on this MIUI ROM. Using single camera with fast flip."
                )
            }
            rebindCameras()
            return
        }
        if (mode == CameraMode.DUAL_BACK_ULTRAWIDE && !caps.supportsConcurrentBackUltrawide) {
            _uiState.update {
                it.copy(
                    bannerMessage = "Dual Back (Main + Ultrawide) concurrent stream is not exposed by this device HAL."
                )
            }
            return
        }

        val isDual = mode == CameraMode.DUAL_FRONT_BACK || mode == CameraMode.DUAL_BACK_ULTRAWIDE
        var tier = _uiState.value.profileTier
        if (isDual && !tier.allowsDualCamera) {
            tier = RecordingProfileTier.FHD_1080P30_DUAL_DUAL
        }
        _uiState.update { it.copy(cameraMode = mode, profileTier = tier, bannerMessage = null) }
        rebindCameras()
    }

    fun quickFlipSingleCamera() {
        val current = _uiState.value.cameraMode
        val next = if (current == CameraMode.SINGLE_BACK) CameraMode.SINGLE_FRONT else CameraMode.SINGLE_BACK
        setCameraMode(next)
    }

    fun setDualLayout(layout: DualLayout) {
        glCompositor.dualLayout = layout
        _uiState.update { it.copy(dualLayout = layout) }
    }

    fun toggleSwapCameras() {
        val next = !_uiState.value.swapCameras
        glCompositor.swapCameras = next
        _uiState.update { it.copy(swapCameras = next) }
    }

    fun setOutputMode(mode: OutputMode) {
        if (_uiState.value.recordingState != RecordingState.IDLE) return
        var tier = _uiState.value.profileTier
        if (mode == OutputMode.BOTH && tier == RecordingProfileTier.UHD_4K30_SINGLE) {
            tier = RecordingProfileTier.FHD_1080P30_SINGLE_DUAL
        }
        glCompositor.outputMode = mode
        _uiState.update { it.copy(outputMode = mode, profileTier = tier) }
    }

    fun setProfileTier(tier: RecordingProfileTier) {
        if (_uiState.value.recordingState != RecordingState.IDLE) return
        val state = _uiState.value
        val adjustedMode = if (!tier.allowsDualCamera &&
            (state.cameraMode == CameraMode.DUAL_FRONT_BACK || state.cameraMode == CameraMode.DUAL_BACK_ULTRAWIDE)
        ) {
            CameraMode.SINGLE_BACK
        } else {
            state.cameraMode
        }
        val adjustedOutput = if (!tier.allowsDualOutput && state.outputMode == OutputMode.BOTH) {
            OutputMode.PORTRAIT_ONLY
        } else {
            state.outputMode
        }
        _uiState.update {
            it.copy(profileTier = tier, cameraMode = adjustedMode, outputMode = adjustedOutput)
        }
        rebindCameras()
    }

    fun updatePipInset(deltaX: Float, deltaY: Float, scaleFactor: Float = 1f) {
        val current = _uiState.value.pipInset
        val next = PipInsetRect(
            x = current.x + deltaX,
            y = current.y + deltaY,
            width = current.width * scaleFactor,
            height = current.height * scaleFactor
        ).clamped()
        glCompositor.pipInset = next
        _uiState.update { it.copy(pipInset = next) }
    }

    fun updatePortraitHorizontalBias(delta: Float) {
        val next = (_uiState.value.cropOffsets.portraitHorizontalBias + delta).coerceIn(-1f, 1f)
        val offsets = _uiState.value.cropOffsets.copy(portraitHorizontalBias = next)
        glCompositor.cropOffsets = offsets
        _uiState.update { it.copy(cropOffsets = offsets) }
    }

    fun updateLandscapeVerticalBias(delta: Float) {
        val next = (_uiState.value.cropOffsets.landscapeVerticalBias + delta).coerceIn(-1f, 1f)
        val offsets = _uiState.value.cropOffsets.copy(landscapeVerticalBias = next)
        glCompositor.cropOffsets = offsets
        _uiState.update { it.copy(cropOffsets = offsets) }
    }

    fun toggleRecordOrStop() {
        when (_uiState.value.recordingState) {
            RecordingState.IDLE -> {
                val delaySec = _uiState.value.timerDelaySec
                if (delaySec > 0) {
                    startCountdown(delaySec)
                } else {
                    startRecordingNow()
                }
            }
            RecordingState.COUNTDOWN -> {
                countdownJob?.cancel()
                _uiState.update { it.copy(recordingState = RecordingState.IDLE, countdownSecRemaining = 0) }
            }
            RecordingState.RECORDING, RecordingState.PAUSED -> stopRecordingNow()
            RecordingState.FINALIZING -> Unit
        }
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            _uiState.update { it.copy(recordingState = RecordingState.COUNTDOWN, countdownSecRemaining = seconds) }
            for (rem in seconds downTo 1) {
                _uiState.update { it.copy(countdownSecRemaining = rem) }
                delay(1000L)
            }
            _uiState.update { it.copy(countdownSecRemaining = 0) }
            startRecordingNow()
        }
    }

    private fun startRecordingNow() {
        val state = _uiState.value
        val isDual = state.cameraMode == CameraMode.DUAL_FRONT_BACK ||
            state.cameraMode == CameraMode.DUAL_BACK_ULTRAWIDE
        val audioDev = state.selectedAudioId?.let { audioDeviceMap[it] }

        runCatching {
            val app = getApplication<Application>()
            val svcIntent = Intent(app, RecordingForegroundService::class.java)
                .setAction(RecordingForegroundService.ACTION_START)
            ContextCompat.startForegroundService(app, svcIntent)

            dualMediaRecorder.startRecording(
                outputMode = state.outputMode,
                tier = state.profileTier,
                codecType = state.codecType,
                saveRawStreams = state.saveRawStreams,
                isDualCamera = isDual,
                preferredAudioDevice = audioDev,
                onEncoderFailure = { tag, err ->
                    viewModelScope.launch {
                        handleEncoderFailure(tag, err)
                    }
                }
            )
            _uiState.update { it.copy(recordingState = RecordingState.RECORDING, elapsedSec = 0L) }
            startElapsedTicker()
        }.onFailure { err ->
            stepDownRecordingProfile("Encoder startup failed (${err.message}). Stepping down quality.")
        }
    }

    fun togglePauseResume() {
        val state = _uiState.value.recordingState
        if (state == RecordingState.RECORDING) {
            dualMediaRecorder.setPaused(true)
            _uiState.update { it.copy(recordingState = RecordingState.PAUSED) }
            updateForegroundServiceNotification()
        } else if (state == RecordingState.PAUSED) {
            dualMediaRecorder.setPaused(false)
            _uiState.update { it.copy(recordingState = RecordingState.RECORDING) }
            updateForegroundServiceNotification()
        }
    }

    fun stopRecordingNow() {
        timerJob?.cancel()
        _uiState.update { it.copy(recordingState = RecordingState.FINALIZING) }
        viewModelScope.launch {
            dualMediaRecorder.stopRecording()
            val app = getApplication<Application>()
            app.startService(
                Intent(app, RecordingForegroundService::class.java)
                    .setAction(RecordingForegroundService.ACTION_STOP)
            )
            _uiState.update { it.copy(recordingState = RecordingState.IDLE, elapsedSec = 0L) }
            refreshGallery()
        }
    }

    private fun startElapsedTicker() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                if (_uiState.value.recordingState == RecordingState.RECORDING) {
                    _uiState.update { it.copy(elapsedSec = it.elapsedSec + 1) }
                    updateForegroundServiceNotification()
                }
            }
        }
    }

    private fun updateForegroundServiceNotification() {
        val state = _uiState.value
        val mins = state.elapsedSec / 60
        val secs = state.elapsedSec % 60
        val formatted = "%02d:%02d".format(mins, secs)
        val app = getApplication<Application>()
        app.startService(
            Intent(app, RecordingForegroundService::class.java)
                .setAction(RecordingForegroundService.ACTION_UPDATE)
                .putExtra(RecordingForegroundService.EXTRA_ELAPSED, formatted)
                .putExtra(
                    RecordingForegroundService.EXTRA_PAUSED,
                    state.recordingState == RecordingState.PAUSED
                )
        )
    }

    /**
     * Explicit fallback chain:
     * 1080p30 Dual+Dual -> 720p30 Dual+Dual -> 1080p30 Single+Dual -> 1080p30 Single+Single
     */
    private fun stepDownRecordingProfile(reason: String) {
        val current = _uiState.value.profileTier
        val nextTier = when (current) {
            RecordingProfileTier.UHD_4K30_SINGLE -> RecordingProfileTier.FHD_1080P30_SINGLE_SINGLE
            RecordingProfileTier.FHD_1080P30_DUAL_DUAL -> RecordingProfileTier.HD_720P30_DUAL_DUAL
            RecordingProfileTier.HD_720P30_DUAL_DUAL -> RecordingProfileTier.FHD_1080P30_SINGLE_DUAL
            RecordingProfileTier.FHD_1080P30_SINGLE_DUAL -> RecordingProfileTier.FHD_1080P30_SINGLE_SINGLE
            RecordingProfileTier.FHD_1080P30_SINGLE_SINGLE -> RecordingProfileTier.FHD_1080P30_SINGLE_SINGLE
        }
        val nextMode = if (!nextTier.allowsDualCamera) CameraMode.SINGLE_BACK else _uiState.value.cameraMode
        val nextOut = if (!nextTier.allowsDualOutput) OutputMode.PORTRAIT_ONLY else _uiState.value.outputMode

        glCompositor.outputMode = nextOut
        _uiState.update {
            it.copy(
                profileTier = nextTier,
                cameraMode = nextMode,
                outputMode = nextOut,
                bannerMessage = "$reason Active profile: ${nextTier.label}."
            )
        }
        rebindCameras()
    }

    private fun stepDownFromConcurrentFailure(reason: String) {
        _uiState.update {
            it.copy(
                cameraMode = CameraMode.SINGLE_BACK,
                profileTier = RecordingProfileTier.FHD_1080P30_SINGLE_DUAL,
                bannerMessage = reason
            )
        }
        rebindCameras()
    }

    private fun handleEncoderFailure(tag: String, err: Throwable) {
        if (_uiState.value.recordingState == RecordingState.RECORDING) {
            stopRecordingNow()
        }
        stepDownRecordingProfile("Encoder '$tag' encountered ${err.message}.")
    }

    private fun handleThermalChange(tier: ThermalTier) {
        _uiState.update {
            it.copy(debugStats = it.debugStats.copy(thermalTier = tier))
        }
        if ((tier == ThermalTier.MODERATE || tier == ThermalTier.SEVERE || tier == ThermalTier.CRITICAL) &&
            _uiState.value.recordingState == RecordingState.IDLE
        ) {
            if (_uiState.value.profileTier == RecordingProfileTier.UHD_4K30_SINGLE ||
                _uiState.value.profileTier == RecordingProfileTier.FHD_1080P30_DUAL_DUAL
            ) {
                stepDownRecordingProfile("Device temperature ${tier.label}: proactively stepping down before throttling.")
            }
        }
    }

    fun toggleTorch() {
        val next = !_uiState.value.torchEnabled
        cameraController.setTorch(next)
        _uiState.update { it.copy(torchEnabled = next) }
    }

    fun setZoom(linearZoom: Float) {
        cameraController.setLinearZoom(linearZoom)
        _uiState.update { it.copy(linearZoom = linearZoom.coerceIn(0f, 1f)) }
    }

    fun tapToFocus(nx: Float, ny: Float) {
        cameraController.tapToFocus(nx, ny)
        _uiState.update { it.copy(focusPointNormalized = nx to ny) }
        viewModelScope.launch {
            delay(1800L)
            _uiState.update { it.copy(focusPointNormalized = null) }
        }
    }

    fun cycleTimerDelay() {
        val next = when (_uiState.value.timerDelaySec) {
            0 -> 3
            3 -> 5
            5 -> 10
            else -> 0
        }
        _uiState.update { it.copy(timerDelaySec = next) }
    }

    fun toggleGrid() = _uiState.update { it.copy(showGrid = !it.showGrid) }
    fun toggleDebugOverlay() = _uiState.update { it.copy(showDebugOverlay = !it.showDebugOverlay) }
    fun toggleOrientationLock() = _uiState.update { it.copy(orientationLocked = !it.orientationLocked) }
    fun toggleSaveRawStreams() = _uiState.update { it.copy(saveRawStreams = !it.saveRawStreams) }
    fun setCodecType(codec: VideoCodecType) = _uiState.update { it.copy(codecType = codec) }
    fun dismissBanner() = _uiState.update { it.copy(bannerMessage = null) }
    fun setShowMiuiDialog(show: Boolean) = _uiState.update { it.copy(showMiuiGuideDialog = show) }

    fun refreshAudioInputs() {
        val (options, map) = AudioDeviceHelper.getAvailableInputs(getApplication())
        audioDeviceMap = map
        _uiState.update { it.copy(audioOptions = options) }
    }

    fun selectAudioDevice(id: Int?) {
        _uiState.update { it.copy(selectedAudioId = id) }
        dualMediaRecorder.setAudioDevice(id?.let { audioDeviceMap[it] })
    }

    fun checkMiuiEnvironment() {
        val app = getApplication<Application>()
        val isMiui = MiuiCompatibilityHelper.isMiuiDevice()
        val ignored = MiuiCompatibilityHelper.isIgnoringBatteryOptimizations(app)
        _uiState.update {
            it.copy(
                isMiuiDevice = isMiui,
                isBatteryOptimizationIgnored = ignored
            )
        }
    }

    fun refreshGallery() {
        viewModelScope.launch {
            val pairs = galleryRepository.loadGroupedRecordings()
            _uiState.update { it.copy(galleryPairs = pairs) }
        }
    }

    fun createDeleteRequestSender(uris: List<Uri>) = galleryRepository.buildDeleteIntentSender(uris)

    override fun onCleared() {
        super.onCleared()
        thermalMonitor.stop()
        cameraController.release()
        glCompositor.release()
    }
}
