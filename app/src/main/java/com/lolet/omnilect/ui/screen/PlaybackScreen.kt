package com.lolet.omnilect.ui.screen

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.lolet.omnilect.ui.viewmodel.PlaybackUiState
import com.lolet.omnilect.ui.viewmodel.PlaybackViewModel

/**
 * Main playback screen that reactively handles the state of the media composition and ExoPlayer.
 */
@Composable
fun PlaybackScreen(viewModel: PlaybackViewModel) {
    // Lifecycle-aware state collection to conserve resources when backgrounded
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        when (val state = uiState) {
            is PlaybackUiState.Loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(48.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            is PlaybackUiState.Error -> {
                ErrorStateLayout(message = state.message)
            }
            is PlaybackUiState.Success -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    VideoPlayerSurface(player = state.player)
                    VirtualTimelineOverlay(
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }
}

/**
 * Overlay for the virtual timeline controls (Seek Bar).
 */
@Composable
private fun VirtualTimelineOverlay(
    viewModel: PlaybackViewModel,
    modifier: Modifier = Modifier
) {
    val virtualPos by viewModel.virtualPosition.collectAsStateWithLifecycle()
    val virtualDuration by viewModel.virtualDuration.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(16.dp)
    ) {
        Slider(
            value = virtualPos.toFloat(),
            onValueChange = { viewModel.seekToVirtual(it.toLong()) },
            valueRange = 0f..virtualDuration.toFloat().coerceAtLeast(1f),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatMillis(virtualPos),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = formatMillis(virtualDuration),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

private fun formatMillis(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

/**
 * Renders the ExoPlayer surface using an AndroidView.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPlayerSurface(player: ExoPlayer) {
    val context = LocalContext.current

    // Handle playback state based on composable attachment lifecycle
    DisposableEffect(player) {
        player.playWhenReady = true
        onDispose {
            player.playWhenReady = false
        }
    }

    AndroidView(
        factory = {
            PlayerView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                this.player = player
                // Configure PlayerView for our elastic player paradigm
                // Disable default controller since we use our VirtualTimelineOverlay
                useController = false
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { it.player = player }
    )
}

/**
 * Stylized error layout for failure states.
 */
@Composable
private fun ErrorStateLayout(message: String) {
    Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = "Error",
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
