package com.lapcevichme.ambientlight.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView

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
internal fun PlaybackErrorBanner(playbackError: String) {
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
