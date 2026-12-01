package com.rea.contentcam.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.rea.contentcam.model.CameraMode
import com.rea.contentcam.model.DeviceCapabilities
import com.rea.contentcam.model.RecordingProfileTier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Manages CameraX 1.3+ single and concurrent camera binding into the GL SurfaceTextures,
 * along with tap-to-focus, zoom, torch, and automatic concurrent-failure fallback.
 */
class CameraController(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var primaryCamera: Camera? = null
    private var secondaryCamera: Camera? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    fun initProvider(
        onReady: (ProcessCameraProvider, DeviceCapabilities) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                cameraProvider = provider
                val caps = CameraCapabilityDetector.detect(context, provider)
                onReady(provider, caps)
            }.onFailure(onError)
        }, ContextCompat.getMainExecutor(context))
    }

    fun bindCameras(
        lifecycleOwner: LifecycleOwner,
        mode: CameraMode,
        tier: RecordingProfileTier,
        capabilities: DeviceCapabilities,
        primarySurfaceTexture: SurfaceTexture,
        secondarySurfaceTexture: SurfaceTexture,
        onBoundAspectRatios: (primaryAspect: Float, secondaryAspect: Float) -> Unit,
        onConcurrentFallbackNeeded: (String) -> Unit
    ) {
        val provider = cameraProvider ?: return
        provider.unbindAll()
        primaryCamera = null
        secondaryCamera = null

        val targetSize = Size(tier.widthLandscape, tier.heightLandscape)
        val resSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    targetSize,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        when (mode) {
            CameraMode.SINGLE_BACK -> {
                val selector = CameraSelector.DEFAULT_BACK_CAMERA
                val preview = buildPreview(resSelector, primarySurfaceTexture, targetSize, tier.fps)
                primaryCamera = provider.bindToLifecycle(lifecycleOwner, selector, preview)
                onBoundAspectRatios(targetSize.width.toFloat() / targetSize.height, 16f / 9f)
            }

            CameraMode.SINGLE_FRONT -> {
                val selector = CameraSelector.DEFAULT_FRONT_CAMERA
                val preview = buildPreview(resSelector, primarySurfaceTexture, targetSize, tier.fps)
                primaryCamera = provider.bindToLifecycle(lifecycleOwner, selector, preview)
                onBoundAspectRatios(targetSize.width.toFloat() / targetSize.height, 16f / 9f)
            }

            CameraMode.DUAL_FRONT_BACK -> {
                if (!capabilities.supportsConcurrentFrontBack) {
                    onConcurrentFallbackNeeded(
                        "Concurrent Front + Back streams are unavailable on this device. Falling back to single camera."
                    )
                    return
                }
                bindConcurrentPair(
                    provider = provider,
                    lifecycleOwner = lifecycleOwner,
                    primarySelector = CameraSelector.DEFAULT_BACK_CAMERA,
                    secondarySelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                    resSelector = resSelector,
                    targetSize = targetSize,
                    fps = tier.fps,
                    primarySurfaceTexture = primarySurfaceTexture,
                    secondarySurfaceTexture = secondarySurfaceTexture,
                    onSuccess = {
                        val aspect = targetSize.width.toFloat() / targetSize.height
                        onBoundAspectRatios(aspect, aspect)
                    },
                    onFailure = { err ->
                        onConcurrentFallbackNeeded(
                            "Concurrent Front + Back binding failed (${err.message}). Stepping down."
                        )
                    }
                )
            }

            CameraMode.DUAL_BACK_ULTRAWIDE -> {
                val uwId = capabilities.ultrawideCameraId
                if (!capabilities.supportsConcurrentBackUltrawide || uwId == null) {
                    onConcurrentFallbackNeeded(
                        "Concurrent Main + Ultrawide is not exposed on this device. Falling back to single camera."
                    )
                    return
                }
                bindConcurrentPair(
                    provider = provider,
                    lifecycleOwner = lifecycleOwner,
                    primarySelector = CameraCapabilityDetector.selectorForCameraId(capabilities.backMainCameraId),
                    secondarySelector = CameraCapabilityDetector.selectorForCameraId(uwId),
                    resSelector = resSelector,
                    targetSize = targetSize,
                    fps = tier.fps,
                    primarySurfaceTexture = primarySurfaceTexture,
                    secondarySurfaceTexture = secondarySurfaceTexture,
                    onSuccess = {
                        val aspect = targetSize.width.toFloat() / targetSize.height
                        onBoundAspectRatios(aspect, aspect)
                    },
                    onFailure = { err ->
                        onConcurrentFallbackNeeded(
                            "Concurrent Main + Ultrawide failed (${err.message}). Stepping down."
                        )
                    }
                )
            }
        }
    }

    private fun bindConcurrentPair(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        primarySelector: CameraSelector,
        secondarySelector: CameraSelector,
        resSelector: ResolutionSelector,
        targetSize: Size,
        fps: Int,
        primarySurfaceTexture: SurfaceTexture,
        secondarySurfaceTexture: SurfaceTexture,
        onSuccess: () -> Unit,
        onFailure: (Throwable) -> Unit
    ) {
        runCatching {
            val previewPrimary = buildPreview(resSelector, primarySurfaceTexture, targetSize, fps)
            val previewSecondary = buildPreview(resSelector, secondarySurfaceTexture, targetSize, fps)

            val config1 = ConcurrentCamera.SingleCameraConfig(
                primarySelector,
                UseCaseGroup.Builder().addUseCase(previewPrimary).build(),
                lifecycleOwner
            )
            val config2 = ConcurrentCamera.SingleCameraConfig(
                secondarySelector,
                UseCaseGroup.Builder().addUseCase(previewSecondary).build(),
                lifecycleOwner
            )

            val concurrent = provider.bindToLifecycle(listOf(config1, config2))
            primaryCamera = concurrent.cameras.getOrNull(0)
            secondaryCamera = concurrent.cameras.getOrNull(1)
            onSuccess()
        }.onFailure(onFailure)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildPreview(
        resolutionSelector: ResolutionSelector,
        surfaceTexture: SurfaceTexture,
        targetSize: Size,
        fps: Int
    ): Preview {
        val builder = Preview.Builder()
            .setResolutionSelector(resolutionSelector)

        // Lock AE target FPS range via Camera2 interop for stable dual-encoder cadence
        Camera2Interop.Extender(builder).setCaptureRequestOption(
            android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
            android.util.Range(fps, fps)
        )

        return builder.build().apply {
            setSurfaceProvider(cameraExecutor) { request ->
                val res = request.resolution
                surfaceTexture.setDefaultBufferSize(res.width, res.height)
                val surface = Surface(surfaceTexture)
                request.provideSurface(surface, cameraExecutor) {
                    surface.release()
                }
            }
        }
    }

    fun setTorch(enabled: Boolean) {
        primaryCamera?.cameraControl?.enableTorch(enabled)
    }

    fun setLinearZoom(linearZoom: Float) {
        primaryCamera?.cameraControl?.setLinearZoom(linearZoom.coerceIn(0f, 1f))
    }

    fun tapToFocus(normalizedX: Float, normalizedY: Float) {
        val cam = primaryCamera ?: return
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val point = factory.createPoint(normalizedX.coerceIn(0f, 1f), normalizedY.coerceIn(0f, 1f))
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    fun release() {
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
    }
}
