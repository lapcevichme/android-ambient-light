package com.lapcevichme.ambientlight.app

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Gradient
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import io.github.lapcevichme.ambientlight.compose.AmbientLightState
import io.github.lapcevichme.ambientlight.compose.ambientBackdrop
import io.github.lapcevichme.ambientlight.compose.ambientSourceBounds
import kotlin.math.roundToInt

@Composable
fun DraggablePipSceneView(
    ambientState: AmbientLightState,
    videoView: View,
    exoPlayer: ExoPlayer,
    videoAspect: Float,
    cropLetterbox: Boolean = false,
    playbackError: String?,
    onEnterFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleToolbar: () -> Unit,
    playerControlsVisible: Boolean,
    onPlayerControlsVisibleChange: (Boolean) -> Unit
) {
    var hasDragged by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.Black)
                .ambientBackdrop(ambientState)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleToolbar
                )
        ) {
            val density = LocalDensity.current
            val containerW = with(density) { maxWidth.toPx() }
            val containerH = with(density) { maxHeight.toPx() }

            val pipW = (containerW * 0.62f).coerceAtLeast(180f)
            val pipH = (pipW / videoAspect.coerceIn(0.5f, 2.5f)).coerceAtMost(containerH * 0.45f)
            val actualPipW = pipH * videoAspect.coerceIn(0.5f, 2.5f)

            var offsetX by remember(containerW, containerH) { mutableFloatStateOf((containerW - actualPipW) / 2f) }
            var offsetY by remember(containerW, containerH) { mutableFloatStateOf((containerH - pipH) / 2f) }

            val minX = with(density) { 12.dp.toPx() }
            val maxX = (containerW - actualPipW - minX).coerceAtLeast(minX)
            val minY = with(density) { 48.dp.toPx() }
            val maxY = (containerH - pipH - with(density) { 96.dp.toPx() }).coerceAtLeast(minY)

            // Material samples positioned right around the starting player so rays wash over them immediately
            PipMaterialSamplesLayer(
                centerGap = with(density) { pipH.toDp() } + 36.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            )

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            offsetX.coerceIn(minX, maxX).roundToInt(),
                            offsetY.coerceIn(minY, maxY).roundToInt()
                        )
                    }
                    .size(
                        width = with(density) { actualPipW.toDp() },
                        height = with(density) { pipH.toDp() }
                    )
                    .ambientSourceBounds(ambientState)
                    .clip(RoundedCornerShape(20.dp))
                    .then(if (cropLetterbox) Modifier else Modifier.background(Color.Black))
                    .pointerInput(maxX, maxY) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            hasDragged = true
                            offsetX = (offsetX + dragAmount.x).coerceIn(minX, maxX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(minY, maxY)
                        }
                    }
            ) {
                key(videoView) {
                    AndroidView(
                        factory = { videoView.detachFromParent() },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                VideoPlayerControls(
                    exoPlayer = exoPlayer,
                    onEnterFullscreen = onEnterFullscreen,
                    onOpenSettings = onOpenSettings,
                    controlsVisible = playerControlsVisible,
                    onControlsVisibleChange = onPlayerControlsVisibleChange
                )
            }

            AnimatedVisibility(
                visible = !hasDragged,
                enter = fadeIn(spring(dampingRatio = 1.0f, stiffness = 1600f)),
                exit = fadeOut(spring(dampingRatio = 1.0f, stiffness = 3800f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0x88000000),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF))
                ) {
                    Text(
                        text = stringResource(R.string.scene_pip_hint),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            if (playbackError != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 96.dp)
                ) {
                    PlaybackErrorBanner(playbackError)
                }
            }
        }
    }
}

@Composable
private fun PipMaterialSamplesLayer(
    centerGap: Dp,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = modifier.navigationBarsPadding()
    ) {
        // Top row: Clear glass (left) + Frosted matte (right)
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0x12FFFFFF),
                border = BorderStroke(1.dp, Color(0x28FFFFFF)),
                modifier = Modifier
                    .weight(1f)
                    .height(82.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BlurOn,
                        contentDescription = null,
                        tint = Color(0xDDFFFFFF),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.scene_pip_mat_glass),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.scene_pip_mat_glass_sub),
                            color = Color(0xAAFFFFFF),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0x29FFFFFF),
                border = BorderStroke(1.dp, Color(0x3DFFFFFF)),
                modifier = Modifier
                    .weight(1f)
                    .height(82.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Gradient,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.scene_pip_mat_frosted),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.scene_pip_mat_frosted_sub),
                            color = Color(0xCCFFFFFF),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(centerGap))

        // Bottom row: Solid opaque tile (left) + Raw typography & outlined icons (right)
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF141416),
                border = BorderStroke(1.dp, Color(0x26FFFFFF)),
                modifier = Modifier
                    .weight(1f)
                    .height(82.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Layers,
                        contentDescription = null,
                        tint = Color(0xCCFFFFFF),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.scene_pip_mat_solid),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.scene_pip_mat_solid_sub),
                            color = Color(0x99FFFFFF),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(82.dp)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.scene_pip_mat_text),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.scene_pip_mat_text_sub),
                    color = Color(0xBBFFFFFF),
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        tint = Color(0xDDFFFFFF),
                        modifier = Modifier.size(18.dp)
                    )
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        tint = Color(0xCCFFFFFF),
                        modifier = Modifier.size(18.dp)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = null,
                        tint = Color(0xBBFFFFFF),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
