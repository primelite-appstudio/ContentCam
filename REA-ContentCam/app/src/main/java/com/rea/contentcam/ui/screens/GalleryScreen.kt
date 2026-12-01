package com.rea.contentcam.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.rea.contentcam.model.GalleryPairGroup
import com.rea.contentcam.model.GalleryVideoItem
import com.rea.contentcam.viewmodel.ContentCamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    pairs: List<GalleryPairGroup>,
    viewModel: ContentCamViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var previewItem by remember { mutableStateOf<GalleryVideoItem?>(null) }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.refreshGallery()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshGallery()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("REA ContentCam Gallery") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (pairs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No recordings yet in Movies/REA ContentCam",
                    color = Color.Gray
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(pairs, key = { it.timestampKey }) { group ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF18181B), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(group.timestampKey, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(group.formattedDate, color = Color.Gray, fontSize = 12.sp)
                            }
                            Row {
                                IconButton(onClick = {
                                    val uris = listOfNotNull(group.portrait?.uri, group.landscape?.uri)
                                    if (uris.isNotEmpty()) {
                                        val share = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                            type = "video/mp4"
                                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share Dual Recording"))
                                    }
                                }) {
                                    Icon(Icons.Default.Share, contentDescription = "Share Pair")
                                }
                                IconButton(onClick = {
                                    val allUris = buildList {
                                        group.portrait?.uri?.let(::add)
                                        group.landscape?.uri?.let(::add)
                                        group.rawStreams.forEach { add(it.uri) }
                                    }
                                    if (allUris.isNotEmpty()) {
                                        val sender = viewModel.createDeleteRequestSender(allUris)
                                        deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                    }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Pair", tint = Color(0xFFEF4444))
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            group.portrait?.let { item ->
                                GalleryTile(
                                    label = "9:16 Portrait",
                                    accent = Color(0xFFF59E0B),
                                    item = item,
                                    onPlay = { previewItem = item },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            group.landscape?.let { item ->
                                GalleryTile(
                                    label = "16:9 Landscape",
                                    accent = Color(0xFF38BDF8),
                                    item = item,
                                    onPlay = { previewItem = item },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        if (group.rawStreams.isNotEmpty()) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Text(
                                text = "+ ${group.rawStreams.size} raw camera stream(s)",
                                color = Color.Gray,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    previewItem?.let { item ->
        VideoPreviewDialog(item = item, onDismiss = { previewItem = null })
    }
}

@Composable
private fun GalleryTile(
    label: String,
    accent: Color,
    item: GalleryVideoItem,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color(0xFF09090B), RoundedCornerShape(8.dp))
            .clickable(onClick = onPlay)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(label, color = accent, fontWeight = FontWeight.Medium, fontSize = 12.sp)
            Icon(Icons.Default.PlayCircle, contentDescription = "Play", tint = Color.White)
        }
        val mb = item.sizeBytes / (1024f * 1024f)
        val sec = item.durationMs / 1000
        Text("${sec}s · ${"%.1f".format(mb)} MB", color = Color.Gray, fontSize = 11.sp)
    }
}

@Composable
private fun VideoPreviewDialog(item: GalleryVideoItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val player = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(item.uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.displayName, fontSize = 14.sp) },
        text = {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply { this.player = player }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
