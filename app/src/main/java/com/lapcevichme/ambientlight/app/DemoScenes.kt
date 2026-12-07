package com.lapcevichme.ambientlight.app

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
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
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView
import com.lapcevichme.ambientlight.player.InterceptingTextureView
import kotlin.math.roundToInt

enum class DemoScene(val icon: ImageVector, val labelRes: Int) {
    YOUTUBE(Icons.Rounded.OndemandVideo, R.string.scene_youtube),
    BLACK(Icons.Rounded.DarkMode, R.string.scene_black),
    PIP(Icons.Rounded.PictureInPictureAlt, R.string.scene_pip)
}

/**
 * Material 3 Expressive Floating Toolbar:
 * - 64dp container height, fully rounded pill shape, 16dp horizontal window margin.
 * - Expressive Fast Spatial spring (damping=0.6, stiffness=800) for chip expansion.
 * - Expressive Fast Effects spring (damping=1.0, stiffness=3800) for color/alpha (no overshoot).
 * - Paired with a trailing action pill for video source sheet & ambient settings sheet.
 */
@Composable
fun ExpressiveFloatingToolbar(
    currentScene: DemoScene,
    visible: Boolean,
    onSelectScene: (DemoScene) -> Unit,
    onOpenVideoSource: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(spring(dampingRatio = 1.0f, stiffness = 1600f)) +
            slideInVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) { it / 2 },
        exit = fadeOut(spring(dampingRatio = 1.0f, stiffness = 3800f)) +
            slideOutVertically(spring(dampingRatio = 0.9f, stiffness = 700f)) { it / 2 },
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Main M3 Expressive Floating Toolbar pill (64dp height)
            Surface(
                shape = CircleShape,
                color = Color(0xCC1C1C1E),
                border = BorderStroke(1.dp, Color(0x2AFFFFFF)),
                shadowElevation = 8.dp,
                modifier = Modifier.height(64.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    DemoScene.entries.forEach { scene ->
                        val selected = scene == currentScene
                        val bgColor by animateColorAsState(
                            targetValue = if (selected) Color.White else Color.Transparent,
                            animationSpec = spring(dampingRatio = 1.0f, stiffness = 3800f),
                            label = "sceneBg"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) Color(0xFF0E0E10) else Color(0xCCFFFFFF),
                            animationSpec = spring(dampingRatio = 1.0f, stiffness = 3800f),
                            label = "sceneContent"
                        )

                        Surface(
                            onClick = { onSelectScene(scene) },
                            shape = CircleShape,
                            color = bgColor,
                            modifier = Modifier
                                .height(48.dp)
                                .animateContentSize(
                                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f)
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = if (selected) 14.dp else 12.dp)
                            ) {
                                Icon(
                                    imageVector = scene.icon,
                                    contentDescription = stringResource(scene.labelRes),
                                    tint = contentColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                if (selected) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(scene.labelRes),
                                        color = contentColor,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Trailing FAB-style action buttons: Video Source + Ambient Settings
            Surface(
                shape = CircleShape,
                color = Color(0xCC1C1C1E),
                border = BorderStroke(1.dp, Color(0x2AFFFFFF)),
                shadowElevation = 8.dp,
                modifier = Modifier.height(64.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 6.dp)
                ) {
                    Surface(
                        onClick = onOpenVideoSource,
                        shape = CircleShape,
                        color = Color.Transparent,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.VideoLibrary,
                                contentDescription = stringResource(R.string.demo_video_source_desc),
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = onOpenSettings,
                        shape = CircleShape,
                        color = Color(0x24FFFFFF),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.ambient_settings_desc),
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSourceBottomSheet(
    backdropView: AmbientBackdropView,
    playbackStatus: String,
    isCardMode: Boolean,
    onCardModeChange: (Boolean) -> Unit,
    useSurfaceView: Boolean,
    onUseSurfaceViewChange: (Boolean) -> Unit,
    isCustomVideo: Boolean,
    onPickGalleryVideo: () -> Unit,
    onResetToSample: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color(0xFF18181A),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color(0x55FFFFFF)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.demo_video_source_title),
                color = Color(0xFF9E9E9E),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(bottom = 14.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = stringResource(R.string.demo_player_mode_title),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isCardMode) stringResource(R.string.demo_player_mode_card_desc)
                        else stringResource(R.string.demo_player_mode_edge_desc),
                        color = Color(0xFFAAAAAA),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
                Switch(
                    checked = isCardMode,
                    onCheckedChange = onCardModeChange,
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

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = stringResource(R.string.demo_surface_mode_title),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (useSurfaceView) stringResource(R.string.demo_surface_mode_surface_desc)
                        else stringResource(R.string.demo_surface_mode_texture_desc),
                        color = Color(0xFFAAAAAA),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
                Switch(
                    checked = useSurfaceView,
                    onCheckedChange = onUseSurfaceViewChange,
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

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    onDismissRequest()
                    onPickGalleryVideo()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF0F0F0F)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = if (isCustomVideo) stringResource(R.string.demo_pick_gallery_another)
                    else stringResource(R.string.demo_pick_gallery),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (isCustomVideo) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onDismissRequest()
                        onResetToSample()
                    },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Text(
                        text = stringResource(R.string.demo_return_sample),
                        fontSize = 14.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            FramesProcessedBadge(
                backdropView = backdropView,
                playbackStatus = playbackStatus,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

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
    val hexLabel = "#%06X".format(bgColorInt and 0xFFFFFF)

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

@Composable
fun DraggablePipSceneView(
    backdropView: AmbientBackdropView,
    onSyncBackdrop: (AmbientBackdropView) -> Unit,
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
    ) { _ ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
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

            AndroidView(
                factory = { backdropView.detachFromParent() },
                update = onSyncBackdrop,
                modifier = Modifier.fillMaxSize()
            )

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

@Composable
private fun PlaybackErrorBanner(playbackError: String) {
    Surface(
        color = Color(0xCC441111),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = stringResource(R.string.demo_playback_error_hint, playbackError),
            color = Color(0xFFFF8888),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
