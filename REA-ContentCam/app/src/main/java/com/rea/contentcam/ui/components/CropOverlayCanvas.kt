package com.rea.contentcam.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.rea.contentcam.model.CropOffsets
import com.rea.contentcam.model.DualLayout
import com.rea.contentcam.model.OutputMode
import com.rea.contentcam.model.PipInsetRect

/**
 * Renders interactive live guides over the 1:1 composed viewfinder:
 * - Portrait 9:16 crop window (amber frame, drag horizontally to reframe)
 * - Landscape 16:9 crop window (cyan frame, drag vertically to reframe)
 * - Draggable PiP inset outline when in Dual + PiP layout
 * - Rule-of-thirds grid and tap-to-focus reticle
 */
@Composable
fun CropOverlayCanvas(
    outputMode: OutputMode,
    cropOffsets: CropOffsets,
    isDualPiP: Boolean,
    pipInset: PipInsetRect,
    showGrid: Boolean,
    focusPoint: Pair<Float, Float>?,
    onDragPortraitX: (Float) -> Unit,
    onDragLandscapeY: (Float) -> Unit,
    onDragPip: (dx: Float, dy: Float) -> Unit,
    onTapFocus: (nx: Float, ny: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val nx = (offset.x / size.width).coerceIn(0f, 1f)
                    val ny = (offset.y / size.height).coerceIn(0f, 1f)
                    onTapFocus(nx, ny)
                }
            }
            .pointerInput(outputMode, isDualPiP, pipInset) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val squareSide = minOf(size.width, size.height).toFloat().coerceAtLeast(1f)
                    val left = (size.width - squareSide) * 0.5f
                    val top = (size.height - squareSide) * 0.5f
                    val pos = change.position

                    // Check if touch started inside PiP inset
                    if (isDualPiP) {
                        val pipLeft = left + pipInset.x * squareSide
                        val pipTop = top + pipInset.y * squareSide
                        val pipRight = pipLeft + pipInset.width * squareSide
                        val pipBottom = pipTop + pipInset.height * squareSide
                        if (pos.x in pipLeft..pipRight && pos.y in pipTop..pipBottom) {
                            onDragPip(dragAmount.x / squareSide, dragAmount.y / squareSide)
                            return@detectDragGestures
                        }
                    }

                    // Otherwise route dominant axis drag to Portrait (horizontal) or Landscape (vertical)
                    if (kotlin.math.abs(dragAmount.x) >= kotlin.math.abs(dragAmount.y)) {
                        if (outputMode == OutputMode.BOTH || outputMode == OutputMode.PORTRAIT_ONLY) {
                            onDragPortraitX((dragAmount.x / squareSide) * 2.2f)
                        }
                    } else {
                        if (outputMode == OutputMode.BOTH || outputMode == OutputMode.LANDSCAPE_ONLY) {
                            onDragLandscapeY((dragAmount.y / squareSide) * 2.2f)
                        }
                    }
                }
            }
    ) {
        val squareSide = minOf(size.width, size.height)
        val originX = (size.width - squareSide) * 0.5f
        val originY = (size.height - squareSide) * 0.5f

        // Rule of thirds inside the 1:1 master area
        if (showGrid) {
            val gridColor = Color.White.copy(alpha = 0.22f)
            for (i in 1..2) {
                val x = originX + squareSide * (i / 3f)
                val y = originY + squareSide * (i / 3f)
                drawLine(gridColor, Offset(x, originY), Offset(x, originY + squareSide), strokeWidth = 1.5f)
                drawLine(gridColor, Offset(originX, y), Offset(originX + squareSide, y), strokeWidth = 1.5f)
            }
        }

        // Portrait 9:16 crop guide (height = squareSide, width = 9/16 * squareSide)
        if (outputMode == OutputMode.PORTRAIT_ONLY || outputMode == OutputMode.BOTH) {
            val pWidth = squareSide * (9f / 16f)
            val maxShift = squareSide - pWidth
            val pLeft = originX + maxShift * 0.5f * (1f + cropOffsets.portraitHorizontalBias)
            drawRect(
                color = Color(0xFFF59E0B),
                topLeft = Offset(pLeft, originY),
                size = Size(pWidth, squareSide),
                style = Stroke(width = 3.5f)
            )
        }

        // Landscape 16:9 crop guide (width = squareSide, height = 9/16 * squareSide)
        if (outputMode == OutputMode.LANDSCAPE_ONLY || outputMode == OutputMode.BOTH) {
            val lHeight = squareSide * (9f / 16f)
            val maxShift = squareSide - lHeight
            val lTop = originY + maxShift * 0.5f * (1f + cropOffsets.landscapeVerticalBias)
            drawRect(
                color = Color(0xFF38BDF8),
                topLeft = Offset(originX, lTop),
                size = Size(squareSide, lHeight),
                style = Stroke(
                    width = 3.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f), 0f)
                )
            )
        }

        // PiP interactive drag handle border
        if (isDualPiP) {
            val pipLeft = originX + pipInset.x * squareSide
            val pipTop = originY + pipInset.y * squareSide
            val pipW = pipInset.width * squareSide
            val pipH = pipInset.height * squareSide
            drawRoundRect(
                color = Color.White.copy(alpha = 0.7f),
                topLeft = Offset(pipLeft, pipTop),
                size = Size(pipW, pipH),
                cornerRadius = CornerRadius(24f, 24f),
                style = Stroke(width = 2.5f)
            )
        }

        // Tap-to-focus reticle
        focusPoint?.let { (fx, fy) ->
            val cx = fx * size.width
            val cy = fy * size.height
            drawCircle(
                color = Color(0xFFF59E0B),
                radius = 42f,
                center = Offset(cx, cy),
                style = Stroke(width = 3f)
            )
        }
    }
}
