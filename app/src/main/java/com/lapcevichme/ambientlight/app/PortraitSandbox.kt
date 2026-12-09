package com.lapcevichme.ambientlight.app

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

@Composable
fun PortraitSandboxView(
    backdropView: AmbientBackdropView,
    onSyncBackdrop: (AmbientBackdropView) -> Unit,
    videoView: View,
    exoPlayer: ExoPlayer,
    videoAspect: Float,
    activeVideoTitle: String,
    activeBundledResId: Int?,
    onSelectBundledVideo: (rawResId: Int, title: String) -> Unit,
    onEnterFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    playbackError: String?,
    isCardMode: Boolean,
    cropLetterbox: Boolean = false,
    onUpdateVideoTitle: (String) -> Unit,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit
) {
    var showEditTitleDialog by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    if (showEditTitleDialog) {
        val defaultSampleTitle = stringResource(R.string.demo_default_video_title)
        val offlineSampleTitle = stringResource(R.string.demo_sample_offline)
        val initialDialogTitle = if (activeVideoTitle.startsWith("sample_") || activeVideoTitle == offlineSampleTitle) {
            defaultSampleTitle
        } else {
            activeVideoTitle
        }
        EditVideoTitleDialog(
            initialTitle = initialDialogTitle,
            onDismissRequest = { showEditTitleDialog = false },
            onConfirm = onUpdateVideoTitle
        )
    }

    Scaffold(
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(bottom = innerPadding.calculateBottomPadding())
                .fillMaxSize()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
        ) {
            // STAGE CONTAINER: Houses the Ambient Backdrop and Player + Video metadata.
            // Scrolls naturally with the page content; no duplicated ghost player.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
            ) {
                // LAYER 0: Ambient Backdrop View matching the video + metadata stage
                AndroidView(
                    factory = {
                        backdropView.detachFromParent()
                    },
                    update = onSyncBackdrop,
                    modifier = Modifier.matchParentSize()
                )

                // LAYER 1: Active Video and Metadata UI sitting directly over the ambient glow
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Generous headroom extending behind status bar so upward ambient glow rays illuminate behind clock and battery icons
                    Spacer(modifier = Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    if (isCardMode) {
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    // Video Player (edge-to-edge full width or card mode with rounded corners).
                    // Sized to the real video aspect ratio; tall videos are height-capped and centered.
                    val maxPlayerHeight = LocalConfiguration.current.screenHeightDp.dp * 0.6f
                    val playerSlotModifier = if (isCardMode) {
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .heightIn(max = maxPlayerHeight)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxPlayerHeight)
                    }
                    val playerModifier = if (isCardMode) {
                        Modifier
                            .aspectRatio(videoAspect)
                            .clip(RoundedCornerShape(12.dp))
                            .then(if (cropLetterbox) Modifier else Modifier.background(Color.Black))
                    } else {
                        Modifier
                            .aspectRatio(videoAspect)
                            .then(if (cropLetterbox) Modifier else Modifier.background(Color.Black))
                    }

                    Box(
                        modifier = playerSlotModifier,
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = playerModifier
                        ) {
                            key(videoView) {
                                AndroidView(
                                    factory = {
                                        videoView.detachFromParent()
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Overlaid controls with Scrubber, Play/Pause, Fullscreen toggle, and Settings gear
                            VideoPlayerControls(
                                exoPlayer = exoPlayer,
                                onEnterFullscreen = onEnterFullscreen,
                                onOpenSettings = onOpenSettings,
                                controlsVisible = controlsVisible,
                                onControlsVisibleChange = onControlsVisibleChange
                            )
                        }
                    }

                    // Playback status or error indicator
                    if (playbackError != null) {
                        PlaybackErrorBanner(playbackError)
                    }

                    // Mock YouTube Interface with Translucent Frosted Glass UI (Physically lit by AGSL backdrop)
                    MockYouTubeContent(
                        title = activeVideoTitle,
                        onTitleClick = { showEditTitleDialog = true }
                    )

                    // Translucent Up Next cards sitting over the same ambient backdrop
                    SuggestedVideosFeed(
                        activeBundledResId = activeBundledResId,
                        onSelectVideo = { resId, title ->
                            onSelectBundledVideo(resId, title)
                            scope.launch { scrollState.animateScrollTo(0) }
                        }
                    )

                    // Generous scroll runway so the player can be scrolled completely off-screen
                    Spacer(modifier = Modifier.height(560.dp))
                }
            }
        }
    }
}

@Composable
fun EditVideoTitleDialog(
    initialTitle: String,
    onDismissRequest: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(R.string.edit_video_title),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.edit_video_title_hint)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color(0x66FFFFFF),
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color(0xFFAAAAAA)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (text.isNotBlank()) {
                        onConfirm(text.trim())
                    }
                    onDismissRequest()
                }
            ) {
                Text(
                    text = stringResource(R.string.edit_video_title_save),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(
                    text = stringResource(R.string.edit_video_title_cancel),
                    color = Color(0xFFAAAAAA)
                )
            }
        },
        containerColor = Color(0xFF242424),
        shape = RoundedCornerShape(16.dp)
    )
}
