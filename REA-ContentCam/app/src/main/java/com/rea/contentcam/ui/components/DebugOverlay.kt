package com.rea.contentcam.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rea.contentcam.model.DebugStats

@Composable
fun DebugOverlay(stats: DebugStats, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = "Profile: ${stats.activeTier.shortCode}",
            color = Color(0xFFF59E0B),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
        Text(
            text = "Preview: ${"%.1f".format(stats.previewFps)} fps",
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
        Text(
            text = "9:16 Enc: ${"%.1f".format(stats.portraitFps)} fps (drop ${stats.droppedFramesPortrait})",
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
        Text(
            text = "16:9 Enc: ${"%.1f".format(stats.landscapeFps)} fps (drop ${stats.droppedFramesLandscape})",
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
        Text(
            text = "Thermal: ${stats.thermalTier.label}",
            color = Color(0xFF38BDF8),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
    }
}
