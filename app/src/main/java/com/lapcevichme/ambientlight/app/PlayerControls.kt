package com.lapcevichme.ambientlight.app

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

internal fun formatTimeMs(millis: Long): String {
    if (millis <= 0L) return "0:00"
    val totalSeconds = (millis / 1000).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

@Composable
fun VideoPlayerControls(
    exoPlayer: ExoPlayer,
    modifier: Modifier = Modifier,
    isFullscreen: Boolean = false,
    videoTitle: String? = null,
    isAmbientEnabled: Boolean? = null,
    onToggleAmbient: ((Boolean) -> Unit)? = null,
    onEnterFullscreen: (() -> Unit)? = null,
    onExitFullscreen: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    controlsVisible: Boolean? = null,
    onControlsVisibleChange: ((Boolean) -> Unit)? = null
) {
    var isPlaying by remember { mutableStateOf(exoPlayer.isPlaying) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }
    var localShowControls by remember { mutableStateOf(true) }
    val showControls = controlsVisible ?: localShowControls
    val setShowControls: (Boolean) -> Unit = { visible ->
        if (onControlsVisibleChange != null) {
            onControlsVisibleChange(visible)
        } else {
            localShowControls = visible
        }
    }

    // Auto-hide controls after 3.5 seconds of playback
    LaunchedEffect(showControls, isPlaying, isScrubbing) {
        if (showControls && isPlaying && !isScrubbing) {
            delay(3500.milliseconds)
            setShowControls(false)
        }
    }

    // Continual position tracker
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isScrubbing) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                durationMs = exoPlayer.duration.coerceAtLeast(0L)
            }
            isPlaying = exoPlayer.isPlaying
            delay(200.milliseconds)
        }
    }

    val hPadding = if (isFullscreen) 24.dp else 12.dp
    val vPadding = if (isFullscreen) 16.dp else 8.dp
    val fullscreenAction = if (isFullscreen) onExitFullscreen else onEnterFullscreen

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable { setShowControls(!showControls) }
    ) {
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x99000000),
                            0.28f to Color(0x22000000),
                            0.72f to Color(0x22000000),
                            1.0f to Color(0xB3000000)
                        )
                    )
                    .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
            ) {
                // Top bar: single Row so title and trailing controls never overlap
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = hPadding, vertical = vPadding)
                ) {
                    if (isFullscreen && !videoTitle.isNullOrBlank()) {
                        Text(
                            text = videoTitle,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    if (isFullscreen && isAmbientEnabled != null && onToggleAmbient != null) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0x66000000),
                            border = BorderStroke(1.dp, Color(0x2AFFFFFF))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.demo_ambient_label).trimEnd(':'),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Switch(
                                    checked = isAmbientEnabled,
                                    onCheckedChange = onToggleAmbient,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color(0xFF1E1E1E),
                                        checkedTrackColor = Color.White,
                                        checkedBorderColor = Color.Transparent,
                                        uncheckedThumbColor = Color(0xFFAAAAAA),
                                        uncheckedTrackColor = Color(0x28FFFFFF),
                                        uncheckedBorderColor = Color(0x33FFFFFF)
                                    )
                                )
                            }
                        }
                    }

                    if (onOpenSettings != null) {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.ambient_settings_desc),
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                // Center: Play / Pause Button
                Surface(
                    shape = CircleShape,
                    color = Color(0x88000000),
                    modifier = Modifier
                        .size(if (isFullscreen) 58.dp else 48.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .clickable {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                                isPlaying = false
                            } else {
                                exoPlayer.play()
                                isPlaying = true
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(if (isFullscreen) 32.dp else 26.dp)
                        )
                    }
                }

                // Bottom bar: Timecode + native Fullscreen/Exit icon + Scrubber
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(start = hPadding, end = hPadding, bottom = vPadding)
                ) {
                    val displayCurrent =
                        if (isScrubbing) scrubPositionMs.toLong() else currentPositionMs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${formatTimeMs(displayCurrent)} / ${formatTimeMs(durationMs)}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )

                        if (fullscreenAction != null) {
                            IconButton(
                                onClick = fullscreenAction,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) {
                                        Icons.Rounded.FullscreenExit
                                    } else {
                                        Icons.Rounded.Fullscreen
                                    },
                                    contentDescription = if (isFullscreen) {
                                        stringResource(R.string.demo_exit_fullscreen)
                                    } else {
                                        null
                                    },
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    val maxSlider = durationMs.coerceAtLeast(1L).toFloat()
                    val sliderVal =
                        if (isScrubbing) scrubPositionMs else currentPositionMs.toFloat()
                    Slider(
                        value = sliderVal.coerceIn(0f, maxSlider),
                        onValueChange = {
                            isScrubbing = true
                            scrubPositionMs = it
                        },
                        onValueChangeFinished = {
                            val targetMs = scrubPositionMs.toLong()
                            currentPositionMs = targetMs
                            exoPlayer.seekTo(targetMs)
                            isScrubbing = false
                        },
                        valueRange = 0f..maxSlider,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color(0x44FFFFFF)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun FullscreenLandscapePlayer(
    backdropView: AmbientBackdropView,
    onSyncBackdrop: (AmbientBackdropView) -> Unit,
    videoView: View,
    exoPlayer: ExoPlayer,
    videoAspect: Float,
    videoTitle: String,
    isEnabled: Boolean,
    cropLetterbox: Boolean = false,
    onToggleEnabled: (Boolean) -> Unit,
    onExitFullscreen: () -> Unit,
    onOpenSettings: (() -> Unit)? = null
) {
    var showControls by remember { mutableStateOf(true) }

    BackHandler {
        onExitFullscreen()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // LAYER 0: Ambient Backdrop fills the full landscape display (including letterbox/pillarbox bars)
        AndroidView(
            factory = {
                backdropView.detachFromParent()
            },
            update = onSyncBackdrop,
            modifier = Modifier.fillMaxSize()
        )

        // LAYER 1: Centered video at its real aspect ratio
        Box(
            modifier = Modifier
                .aspectRatio(videoAspect)
                .align(Alignment.Center)
                .then(if (cropLetterbox) Modifier else Modifier.background(Color.Black))
        ) {
            key(videoView) {
                AndroidView(
                    factory = {
                        videoView.detachFromParent()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // LAYER 2: Native full-screen player chrome pinned to screen edges
        VideoPlayerControls(
            exoPlayer = exoPlayer,
            isFullscreen = true,
            videoTitle = videoTitle,
            isAmbientEnabled = isEnabled,
            onToggleAmbient = onToggleEnabled,
            onExitFullscreen = onExitFullscreen,
            onOpenSettings = onOpenSettings,
            controlsVisible = showControls,
            onControlsVisibleChange = { showControls = it },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * The backdrop and texture views are shared between the portrait and fullscreen layouts, so a factory
 * may receive a view whose previous AndroidView host has not released it yet.
 */
internal fun <T : View> T.detachFromParent(): T = apply {
    (parent as? ViewGroup)?.removeView(this)
}

@Composable
internal fun FramesProcessedBadge(
    backdropView: AmbientBackdropView,
    playbackStatus: String,
    modifier: Modifier = Modifier
) {
    var framesCount by remember { mutableLongStateOf(backdropView.framesProcessed) }
    LaunchedEffect(backdropView) {
        while (true) {
            framesCount = backdropView.framesProcessed
            delay(500)
        }
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(Color(0xFF4CAF50), CircleShape)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.demo_frames_processed, playbackStatus, framesCount),
            fontSize = 11.sp,
            color = Color(0xFF9E9E9E),
            fontWeight = FontWeight.Medium
        )
    }
}
