package com.lapcevichme.ambientlight.app

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView
import java.util.Locale

@Composable
fun PureBlackSceneView(
    backdropView: AmbientBackdropView,
    onSyncBackdrop: (AmbientBackdropView) -> Unit,
    videoView: View,
    exoPlayer: ExoPlayer,
    videoAspect: Float,
    isCardMode: Boolean,
    cropLetterbox: Boolean = false,
    playbackError: String?,
    onEnterFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleToolbar: () -> Unit,
    showControls: Boolean,
    playerControlsVisible: Boolean,
    onPlayerControlsVisibleChange: (Boolean) -> Unit
) {
    var bgHue by rememberSaveable { mutableFloatStateOf(0f) }
    var bgSat by rememberSaveable { mutableFloatStateOf(0f) }
    var bgVal by rememberSaveable { mutableFloatStateOf(0f) }
    val bgColorInt = android.graphics.Color.HSVToColor(floatArrayOf(bgHue, bgSat, bgVal))
    val bgColor = Color(bgColorInt)
    val hexLabel = String.format(Locale.US, "#%06X", bgColorInt and 0xFFFFFF)

    val presets = listOf(
        0xFF000000.toInt(), // OLED Black
        0xFF0F0F0F.toInt(), // YouTube Dark
        0xFF1A3A5C.toInt(), // Deep Blue
        0xFF19422D.toInt(), // Forest Green
        0xFF421E4D.toInt(), // Deep Purple
        0xFFFFFFFF.toInt()  // Light
    )

    Scaffold(
        containerColor = bgColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleToolbar
                )
        ) {
            AndroidView(
                factory = { backdropView.detachFromParent() },
                update = onSyncBackdrop,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding()),
                contentAlignment = Alignment.Center
            ) {
                val maxPlayerHeight = LocalConfiguration.current.screenHeightDp.dp * 0.56f
                val playerSlotModifier = if (isCardMode) {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .heightIn(max = maxPlayerHeight)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxPlayerHeight)
                }
                val playerModifier = if (isCardMode) {
                    Modifier
                        .aspectRatio(videoAspect)
                        .clip(RoundedCornerShape(16.dp))
                        .then(if (cropLetterbox) Modifier else Modifier.background(Color.Black))
                } else {
                    Modifier
                        .aspectRatio(videoAspect)
                        .then(if (cropLetterbox) Modifier else Modifier.background(Color.Black))
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = playerSlotModifier,
                        contentAlignment = Alignment.Center
                    ) {
                        Box(modifier = playerModifier) {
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
                    }

                    if (playbackError != null) {
                        PlaybackErrorBanner(playbackError)
                    }
                }
            }

            // Top floating backdrop tone slider (#000000 OLED -> #0F0F0F -> #FFFFFF Light)
            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(spring(dampingRatio = 1.0f, stiffness = 1600f)) +
                    slideInVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) { -it / 2 },
                exit = fadeOut(spring(dampingRatio = 1.0f, stiffness = 3800f)) +
                    slideOutVertically(spring(dampingRatio = 0.9f, stiffness = 700f)) { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xCC1C1C1E),
                        border = BorderStroke(1.dp, Color(0x2AFFFFFF)),
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.scene_bg_label),
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = hexLabel,
                                        color = Color(0xAAFFFFFF),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                // Quick preset swatches: OLED, YT Dark, Deep Blue, Deep Green, Deep Purple, Light
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    presets.forEach { presetInt ->
                                        val isCurrent = bgColorInt == presetInt
                                        Surface(
                                            onClick = {
                                                val hsv = FloatArray(3)
                                                android.graphics.Color.colorToHSV(presetInt, hsv)
                                                bgHue = hsv[0]
                                                bgSat = hsv[1]
                                                bgVal = hsv[2]
                                            },
                                            shape = CircleShape,
                                            color = Color(presetInt),
                                            border = BorderStroke(
                                                width = if (isCurrent) 2.dp else 1.dp,
                                                color = if (isCurrent) Color.White else Color(0x66FFFFFF)
                                            ),
                                            modifier = Modifier.size(22.dp)
                                        ) {}
                                    }
                                }
                            }

                            Slider(
                                value = bgVal,
                                onValueChange = { bgVal = it },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color(0x38FFFFFF)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
