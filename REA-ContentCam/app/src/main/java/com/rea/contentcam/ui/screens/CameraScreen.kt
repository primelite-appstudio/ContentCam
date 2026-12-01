package com.rea.contentcam.ui.screens

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.rea.contentcam.model.CameraMode
import com.rea.contentcam.model.DualLayout
import com.rea.contentcam.model.OutputMode
import com.rea.contentcam.model.RecordingProfileTier
import com.rea.contentcam.model.RecordingState
import com.rea.contentcam.model.VideoCodecType
import com.rea.contentcam.ui.components.CropOverlayCanvas
import com.rea.contentcam.ui.components.DebugOverlay
import com.rea.contentcam.ui.components.MiuiSetupDialog
import com.rea.contentcam.viewmodel.ContentCamUiState
import com.rea.contentcam.viewmodel.ContentCamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    state: ContentCamUiState,
    viewModel: ContentCamViewModel,
    onOpenGallery: () -> Unit
) {
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showAudioMenu by remember { mutableStateOf(false) }

    val isDual = state.cameraMode == CameraMode.DUAL_FRONT_BACK ||
        state.cameraMode == CameraMode.DUAL_BACK_ULTRAWIDE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF09090B))
    ) {
        // OpenGL ES Preview SurfaceView
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceReady(holder.surface, width, height)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            viewModel.onPreviewSurfaceReady(holder.surface, width, height)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceReady(null, 1, 1)
                        }
                    })
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Interactive Crop Guides (9:16 horizontal drag, 16:9 vertical drag), PiP drag, Grid, Focus
        CropOverlayCanvas(
            outputMode = state.outputMode,
            cropOffsets = state.cropOffsets,
            isDualPiP = isDual && state.dualLayout == DualLayout.PIP,
            pipInset = state.pipInset,
            showGrid = state.showGrid,
            focusPoint = state.focusPointNormalized,
            onDragPortraitX = viewModel::updatePortraitHorizontalBias,
            onDragLandscapeY = viewModel::updateLandscapeVerticalBias,
            onDragPip = { dx, dy -> viewModel.updatePipInset(dx, dy) },
            onTapFocus = viewModel::tapToFocus,
            modifier = Modifier.fillMaxSize()
        )

        // Top Bar Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = viewModel::toggleTorch) {
                        Icon(
                            if (state.torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Torch",
                            tint = if (state.torchEnabled) Color(0xFFF59E0B) else Color.White
                        )
                    }
                    IconButton(onClick = viewModel::cycleTimerDelay) {
                        Icon(
                            Icons.Default.Timer,
                            contentDescription = "Timer",
                            tint = if (state.timerDelaySec > 0) Color(0xFFF59E0B) else Color.White
                        )
                    }
                    if (state.timerDelaySec > 0) {
                        Text(
                            "${state.timerDelaySec}s",
                            color = Color(0xFFF59E0B),
                            fontSize = 12.sp,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                    IconButton(onClick = viewModel::toggleGrid) {
                        Icon(
                            Icons.Default.GridOn,
                            contentDescription = "Grid",
                            tint = if (state.showGrid) Color(0xFFF59E0B) else Color.White
                        )
                    }
                }

                // Recording Timer Badge
                if (state.recordingState == RecordingState.RECORDING || state.recordingState == RecordingState.PAUSED) {
                    val mins = state.elapsedSec / 60
                    val secs = state.elapsedSec % 60
                    Text(
                        text = "%02d:%02d".format(mins, secs),
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Color(0xFFDC2626), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box {
                        IconButton(onClick = {
                            viewModel.refreshAudioInputs()
                            showAudioMenu = true
                        }) {
                            Icon(Icons.Default.Mic, contentDescription = "Audio Source", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showAudioMenu,
                            onDismissRequest = { showAudioMenu = false }
                        ) {
                            state.audioOptions.forEach { dev ->
                                DropdownMenuItem(
                                    text = { Text(dev.label) },
                                    onClick = {
                                        viewModel.selectAudioDevice(dev.id)
                                        showAudioMenu = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = viewModel::toggleOrientationLock) {
                        Icon(
                            if (state.orientationLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Orientation Lock",
                            tint = if (state.orientationLocked) Color(0xFFF59E0B) else Color.White
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                    }
                }
            }

            // Fallback / Capability / Thermal Banner
            state.bannerMessage?.let { msg ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .background(Color(0xFF27272A).copy(alpha = 0.92f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, color = Color(0xFFFDE68A), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::dismissBanner) {
                        Text("OK", color = Color.White)
                    }
                }
            }

            if (state.showDebugOverlay) {
                Spacer(Modifier.height(6.dp))
                DebugOverlay(stats = state.debugStats)
            }
        }

        // Countdown Overlay
        if (state.recordingState == RecordingState.COUNTDOWN) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = state.countdownSecRemaining.toString(),
                    color = Color.White,
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Bottom Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Zoom Slider
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Zoom", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                Slider(
                    value = state.linearZoom,
                    onValueChange = viewModel::setZoom,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )
                Text(
                    text = "${"%.1f".format(1f + state.linearZoom * 4f)}x",
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }

            // Output Mode Selector (Portrait / Landscape / Both)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutputMode.entries.forEach { out ->
                    FilterChip(
                        selected = state.outputMode == out,
                        onClick = { viewModel.setOutputMode(out) },
                        enabled = state.recordingState == RecordingState.IDLE,
                        label = { Text(out.label, fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Camera Mode Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CameraMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.cameraMode == mode,
                        onClick = { viewModel.setCameraMode(mode) },
                        enabled = state.recordingState == RecordingState.IDLE,
                        label = { Text(mode.label, fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Dual Layout Switcher + Swap (live switchable even while recording)
            if (isDual) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DualLayout.entries.forEach { layout ->
                        FilterChip(
                            selected = state.dualLayout == layout,
                            onClick = { viewModel.setDualLayout(layout) },
                            label = { Text(layout.label, fontSize = 11.sp) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = viewModel::toggleSwapCameras) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = "Swap Cameras", tint = Color.White)
                    }
                }
            }

            // Shutter Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery button
                IconButton(
                    onClick = onOpenGallery,
                    enabled = state.recordingState == RecordingState.IDLE
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = Color.White)
                }

                // Main Record / Stop Shutter
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.25f))
                        .clickable { viewModel.toggleRecordOrStop() },
                    contentAlignment = Alignment.Center
                ) {
                    val isRec = state.recordingState == RecordingState.RECORDING ||
                        state.recordingState == RecordingState.PAUSED
                    Box(
                        modifier = Modifier
                            .size(if (isRec) 28.dp else 56.dp)
                            .clip(if (isRec) RoundedCornerShape(6.dp) else CircleShape)
                            .background(Color(0xFFEF4444))
                    )
                }

                // Pause/Resume during recording OR Fast Flip in Single-Cam mode
                if (state.recordingState == RecordingState.RECORDING || state.recordingState == RecordingState.PAUSED) {
                    IconButton(onClick = viewModel::togglePauseResume) {
                        Icon(
                            if (state.recordingState == RecordingState.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = "Pause/Resume",
                            tint = Color.White
                        )
                    }
                } else {
                    IconButton(onClick = viewModel::quickFlipSingleCamera) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = "Flip Camera", tint = Color.White)
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Recording & Device Settings", style = MaterialTheme.typography.titleMedium)

                Text("Profile Tier", style = MaterialTheme.typography.labelMedium)
                RecordingProfileTier.entries.forEach { tier ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = state.recordingState == RecordingState.IDLE) {
                                viewModel.setProfileTier(tier)
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(tier.label, fontSize = 13.sp)
                        if (state.profileTier == tier) {
                            Text("ACTIVE", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Codec (H.264 / HEVC)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoCodecType.entries.forEach { codec ->
                            FilterChip(
                                selected = state.codecType == codec,
                                onClick = { viewModel.setCodecType(codec) },
                                label = { Text(codec.label) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Also save raw camera streams separately")
                    Switch(
                        checked = state.saveRawStreams,
                        onCheckedChange = { viewModel.toggleSaveRawStreams() }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show Performance Debug Overlay")
                    Switch(
                        checked = state.showDebugOverlay,
                        onCheckedChange = { viewModel.toggleDebugOverlay() }
                    )
                }

                TextButton(
                    onClick = {
                        showSettingsSheet = false
                        viewModel.setShowMiuiDialog(true)
                    }
                ) {
                    Text("Xiaomi Mi 11i / MIUI Battery & Autostart Setup")
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (state.showMiuiGuideDialog) {
        MiuiSetupDialog(
            isBatteryIgnored = state.isBatteryOptimizationIgnored,
            onDismiss = { viewModel.setShowMiuiDialog(false) },
            onRefreshStatus = viewModel::checkMiuiEnvironment
        )
    }
}
