package com.lapcevichme.ambientlight.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView
import com.lapcevichme.ambientlight.ambient.AmbientSettingsBottomSheet
import com.lapcevichme.ambientlight.app.ui.theme.AmbientLightTheme
import com.lapcevichme.ambientlight.compose.rememberAmbientLightState
import com.lapcevichme.ambientlight.compose.rememberAmbientSurfaceConnector
import com.lapcevichme.ambientlight.compose.rememberAmbientVideoConnector
import com.lapcevichme.ambientlight.player.InterceptingTextureView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import androidx.core.net.toUri

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AmbientLightTheme(darkTheme = true) {
                AmbientSandboxScreen()
            }
        }
    }
}

private fun getOfflineDemoUri(packageName: String, rawResId: Int = R.raw.sample_ambient): Uri =
    "android.resource://$packageName/$rawResId".toUri()

private fun isNumericOrCameraId(name: String): Boolean {
    val stripped = name.replace(" ", "").replace("-", "").replace("_", "")
    if (stripped.all { it.isDigit() }) return true
    if (name.startsWith("VID", ignoreCase = true) && name.drop(3).trim(' ', '_', '-').all { it.isDigit() }) return true
    if (name.startsWith("VID_", ignoreCase = true)) return true
    if (name.startsWith("IMG_", ignoreCase = true)) return true
    if (name.startsWith("PXL_", ignoreCase = true)) return true
    return false
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    // 1. Try reading embedded metadata title from MP4 / media container
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val embeddedTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
        if (!embeddedTitle.isNullOrBlank() && !isNumericOrCameraId(embeddedTitle)) {
            return embeddedTitle.trim()
        }
    } catch (_: Throwable) {
        // Fall back to filename
    } finally {
        try {
            retriever.release()
        } catch (_: Throwable) {
        }
    }

    // 2. Query DISPLAY_NAME from ContentResolver
    val rawName = if (uri.scheme == "content") {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    val name = cursor.getString(nameIndex)
                    if (!name.isNullOrBlank()) name else null
                } else null
            }
        } catch (_: Throwable) {
            null
        }
    } else {
        uri.lastPathSegment
    } ?: uri.lastPathSegment

    val cleanName = rawName
        ?.substringBeforeLast('.')
        ?.replace('_', ' ')
        ?.trim()
        ?.ifBlank { null } ?: return null

    // 3. Filter out pure digits (e.g. PhotoPicker ID "1000000042") or camera defaults ("VID_2024...")
    if (isNumericOrCameraId(cleanName)) {
        return null
    }

    return cleanName
}

@SuppressLint("SourceLockedOrientationActivity")
private fun setPlayerOrientation(activity: Activity, isFullscreen: Boolean) {
    activity.requestedOrientation = if (isFullscreen) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
}

@Composable
fun AmbientSandboxScreen() {
    val context = LocalContext.current
    val activity = context as? ComponentActivity

    // Ambient settings state
    val ambientState = rememberAmbientLightState(
        initialSpreadLimit = 0.55f,
        initialFlickerReduction = 10
    )

    var customVideoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var customVideoName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedBundledResId by rememberSaveable { mutableIntStateOf(R.raw.sample_ambient) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showVideoSourceSheet by rememberSaveable { mutableStateOf(false) }
    var isToolbarVisible by rememberSaveable { mutableStateOf(true) }
    var showPlayerControls by remember { mutableStateOf(false) }
    // Hoisted here: portrait scenes leave composition in fullscreen, which drops their saveable state
    var isCardMode by rememberSaveable { mutableStateOf(false) }
    var useSurfaceView by rememberSaveable { mutableStateOf(false) }
    var currentScene by rememberSaveable { mutableStateOf(DemoScene.YOUTUBE) }
    // Playback position and play/pause state survive activity recreation (theme/locale/multi-window changes, process death)
    var savedPositionMs by rememberSaveable { mutableLongStateOf(0L) }
    var savedPlayWhenReady by rememberSaveable { mutableStateOf(true) }

    // Playback state
    var playbackStatusRes by remember { mutableIntStateOf(R.string.demo_status_loading) }
    var playbackErrorCode by remember { mutableStateOf<String?>(null) }
    // Real display aspect ratio of the current video (ExoPlayer stretches frames to fill a bare TextureView)
    var videoAspect by remember { mutableFloatStateOf(16f / 9f) }

    val coroutineScope = rememberCoroutineScope()

    // ExoPlayer lifecycle management
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            playWhenReady = true
        }
    }

    val defaultDemoTitle = stringResource(R.string.demo_sample_offline)
    val defaultGalleryName = stringResource(R.string.gallery_video_default_name)
    // Fallback titles are resolved on every composition so they follow locale changes
    val activeVideoTitle = customVideoName ?: if (customVideoUri != null) defaultGalleryName else defaultDemoTitle
    val playbackStatus = stringResource(playbackStatusRes)
    val playbackError = playbackErrorCode?.let { stringResource(R.string.demo_playback_error, it) }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            if (customVideoUri == uri) {
                playbackErrorCode = null
                exoPlayer.seekTo(0)
                if (exoPlayer.playbackState == Player.STATE_IDLE) {
                    exoPlayer.prepare()
                }
                exoPlayer.play()
            } else {
                savedPositionMs = 0L
                savedPlayWhenReady = true
                customVideoName = null
                customVideoUri = uri
            }
            coroutineScope.launch {
                val resolvedName = withContext(Dispatchers.IO) { queryDisplayName(context, uri) }
                if (customVideoUri == uri) {
                    customVideoName = resolvedName
                }
            }
        }
    }

    // Shared Views attached to the player stage
    val backdropView = remember { AmbientBackdropView(context) }
    val textureView = remember { InterceptingTextureView(context) }
    val surfaceView = remember { SurfaceView(context) }
    val activeVideoView: View = if (useSurfaceView) surfaceView else textureView

    // Handle Orientation and System Bars for Fullscreen
    DisposableEffect(isFullscreen) {
        activity?.let { act ->
            val windowInsetsController =
                WindowCompat.getInsetsController(act.window, act.window.decorView)
            setPlayerOrientation(act, isFullscreen)
            if (isFullscreen) {
                windowInsetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    DisposableEffect(exoPlayer) {
        fun updatePlaybackStatus() {
            playbackStatusRes = when (exoPlayer.playbackState) {
                Player.STATE_IDLE -> R.string.demo_status_stopped
                Player.STATE_BUFFERING -> R.string.demo_status_buffering
                Player.STATE_READY -> if (exoPlayer.playWhenReady) {
                    R.string.demo_status_playing
                } else {
                    R.string.demo_status_paused
                }
                Player.STATE_ENDED -> R.string.demo_status_ended
                else -> R.string.demo_status_stopped
            }
        }

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                updatePlaybackStatus()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updatePlaybackStatus()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Fall back to bundled demo if temporary Photo Picker URI permission expired after process death
                val isLostGalleryUri = customVideoUri != null && (
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                    )
                if (isLostGalleryUri) {
                    savedPositionMs = 0L
                    customVideoName = null
                    customVideoUri = null
                    return
                }
                playbackErrorCode = error.errorCodeName
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    if (ratio.isFinite() && ratio > 0f) {
                        videoAspect = ratio.coerceIn(0.25f, 4f)
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(customVideoUri, selectedBundledResId) {
        playbackErrorCode = null
        backdropView.reset()
        val mediaUri = customVideoUri ?: getOfflineDemoUri(context.packageName, selectedBundledResId)
        exoPlayer.setMediaItem(MediaItem.fromUri(mediaUri), savedPositionMs)
        exoPlayer.playWhenReady = savedPlayWhenReady
        exoPlayer.prepare()
    }

    if (useSurfaceView) {
        rememberAmbientSurfaceConnector(backdropView, surfaceView)
    } else {
        rememberAmbientVideoConnector(backdropView, textureView)
    }

    DisposableEffect(exoPlayer, useSurfaceView) {
        if (useSurfaceView) {
            exoPlayer.clearVideoTextureView(textureView)
            exoPlayer.setVideoSurfaceView(surfaceView)
        } else {
            exoPlayer.clearVideoSurfaceView(surfaceView)
            exoPlayer.setVideoTextureView(textureView)
        }
        onDispose { }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    // Pause in background (no audio behind other apps) and remember the position for recreation
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (resumeOnStart) exoPlayer.play()
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = exoPlayer.playWhenReady
                    savedPlayWhenReady = exoPlayer.playWhenReady
                    savedPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    exoPlayer.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val syncBackdropState: (AmbientBackdropView) -> Unit = remember(ambientState) {
        { view -> ambientState.applyTo(view) }
    }

    val effectiveCropLetterbox = ambientState.isEnabled &&
        ambientState.cropLetterbox &&
        (ambientState.detectLetterbox || ambientState.detectPillarbox) &&
        playbackError == null &&
        !(activeVideoView is SurfaceView && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)

    if (isFullscreen) {
        FullscreenLandscapePlayer(
            backdropView = backdropView,
            onSyncBackdrop = syncBackdropState,
            videoView = activeVideoView,
            exoPlayer = exoPlayer,
            videoAspect = videoAspect,
            videoTitle = activeVideoTitle,
            isEnabled = ambientState.isEnabled,
            cropLetterbox = effectiveCropLetterbox,
            onToggleEnabled = { ambientState.isEnabled = it },
            onExitFullscreen = { isFullscreen = false },
            onOpenSettings = { showSettingsSheet = true }
        )
    } else {
        val sceneAlpha = remember { Animatable(1f) }
        val sceneOffsetX = remember { Animatable(0f) }
        val slideDistancePx = with(LocalDensity.current) { 36.dp.toPx() }
        var displayedScene by rememberSaveable { mutableStateOf(currentScene) }

        val switchSceneAnimated: (DemoScene) -> Unit = { target ->
            if (target != currentScene) {
                val dir = if (target.ordinal > currentScene.ordinal) 1f else -1f
                currentScene = target
                isToolbarVisible = true
                coroutineScope.launch {
                    val outAlpha = launch {
                        sceneAlpha.animateTo(0f, tween(90, easing = FastOutLinearInEasing))
                    }
                    val outSlide = launch {
                        sceneOffsetX.animateTo(-dir * slideDistancePx, tween(90, easing = FastOutLinearInEasing))
                    }
                    outAlpha.join()
                    outSlide.join()

                    // Swap scenes while alpha == 0 so TextureView/BackdropView reparenting is invisible
                    displayedScene = target
                    sceneOffsetX.snapTo(dir * slideDistancePx)

                    launch {
                        sceneAlpha.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
                    }
                    launch {
                        sceneOffsetX.animateTo(0f, tween(200, easing = LinearOutSlowInEasing))
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = sceneAlpha.value
                        translationX = sceneOffsetX.value
                    }
            ) {
                when (displayedScene) {
                    DemoScene.YOUTUBE -> PortraitSandboxView(
                        backdropView = backdropView,
                        onSyncBackdrop = syncBackdropState,
                        videoView = activeVideoView,
                        exoPlayer = exoPlayer,
                        videoAspect = videoAspect,
                        activeVideoTitle = activeVideoTitle,
                        activeBundledResId = if (customVideoUri == null) selectedBundledResId else null,
                        onSelectBundledVideo = { resId, title ->
                            savedPositionMs = 0L
                            savedPlayWhenReady = true
                            customVideoUri = null
                            customVideoName = title
                            selectedBundledResId = resId
                        },
                        onEnterFullscreen = { isFullscreen = true },
                        isCardMode = isCardMode,
                        cropLetterbox = effectiveCropLetterbox,
                        onOpenSettings = { showSettingsSheet = true },
                        playbackError = playbackError,
                        onUpdateVideoTitle = { customVideoName = it },
                        controlsVisible = showPlayerControls,
                        onControlsVisibleChange = { showPlayerControls = it }
                    )

                    DemoScene.BLACK -> PureBlackSceneView(
                        backdropView = backdropView,
                        onSyncBackdrop = syncBackdropState,
                        videoView = activeVideoView,
                        exoPlayer = exoPlayer,
                        videoAspect = videoAspect,
                        isCardMode = isCardMode,
                        cropLetterbox = effectiveCropLetterbox,
                        playbackError = playbackError,
                        onEnterFullscreen = { isFullscreen = true },
                        onOpenSettings = { showSettingsSheet = true },
                        onToggleToolbar = { isToolbarVisible = !isToolbarVisible },
                        showControls = isToolbarVisible,
                        playerControlsVisible = showPlayerControls,
                        onPlayerControlsVisibleChange = { showPlayerControls = it }
                    )

                    DemoScene.PIP -> DraggablePipSceneView(
                        backdropView = backdropView,
                        onSyncBackdrop = syncBackdropState,
                        videoView = activeVideoView,
                        exoPlayer = exoPlayer,
                        videoAspect = videoAspect,
                        cropLetterbox = effectiveCropLetterbox,
                        playbackError = playbackError,
                        onEnterFullscreen = { isFullscreen = true },
                        onOpenSettings = { showSettingsSheet = true },
                        onToggleToolbar = { isToolbarVisible = !isToolbarVisible },
                        playerControlsVisible = showPlayerControls,
                        onPlayerControlsVisibleChange = { showPlayerControls = it }
                    )
                }
            }

            ExpressiveFloatingToolbar(
                currentScene = currentScene,
                visible = if (currentScene == DemoScene.YOUTUBE) true else isToolbarVisible,
                onSelectScene = switchSceneAnimated,
                onOpenVideoSource = { showVideoSourceSheet = true },
                onOpenSettings = { showSettingsSheet = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    if (showVideoSourceSheet) {
        VideoSourceBottomSheet(
            backdropView = backdropView,
            playbackStatus = playbackStatus,
            isCardMode = isCardMode,
            onCardModeChange = { isCardMode = it },
            useSurfaceView = useSurfaceView,
            onUseSurfaceViewChange = { useSurfaceView = it },
            isCustomVideo = customVideoUri != null,
            onPickGalleryVideo = {
                videoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            },
            onResetToSample = {
                savedPositionMs = 0L
                savedPlayWhenReady = true
                customVideoUri = null
                customVideoName = null
                selectedBundledResId = R.raw.sample_ambient
            },
            onDismissRequest = { showVideoSourceSheet = false }
        )
    }

    if (showSettingsSheet) {
        AmbientSettingsBottomSheet(
            state = ambientState,
            onDismissRequest = { showSettingsSheet = false }
        )
    }
}

private fun formatTimeMs(millis: Long): String {
    if (millis <= 0L) return "0:00"
    val totalSeconds = (millis / 1000).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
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
                        Surface(
                            color = Color(0xCC441111),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.demo_playback_error_hint,
                                    playbackError
                                ),
                                color = Color(0xFFFF8888),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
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

@Composable
fun MockYouTubeContent(
    title: String,
    onTitleClick: (() -> Unit)? = null
) {
    val defaultSampleTitle = stringResource(R.string.demo_default_video_title)
    val offlineSampleTitle = stringResource(R.string.demo_sample_offline)
    val displayTitle = if (title.startsWith("sample_") || title == offlineSampleTitle) {
        defaultSampleTitle
    } else {
        title
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        // Video Title (matching YouTube screenshot, tap to edit)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = onTitleClick != null) { onTitleClick?.invoke() }
                .padding(vertical = 2.dp)
        ) {
            Text(
                text = displayTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                lineHeight = 24.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (onTitleClick != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.edit_video_title),
                    tint = Color(0x66FFFFFF),
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Metadata line: @lapcevichme  52K likes  2.3M views  7d ago  more
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            val channelHandle = stringResource(R.string.mock_channel_handle)
            val likesText = stringResource(R.string.mock_likes)
            val viewsText = stringResource(R.string.mock_views)
            val dateText = stringResource(R.string.mock_date)
            val moreText = stringResource(R.string.mock_more)
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    ) {
                        append(channelHandle)
                    }
                    withStyle(SpanStyle(color = Color(0xFFAAAAAA))) {
                        append("  ")
                        append(likesText)
                        append("  ")
                        append(viewsText)
                        append("  ")
                        append(dateText)
                        append("  ")
                    }
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                        append(moreText)
                    }
                },
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Channel Info & Actions Row: Avatar + Subscribe pill + Action icon buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Channel Avatar
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF8D6E63), Color(0xFF4E342E))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.mock_channel_initials),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Subscribe Button
            Button(
                onClick = {},
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black
                ),
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(
                    text = stringResource(R.string.mock_subscribe),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Action Icons Row: Like, Dislike, Share, Save, More
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.ThumbUp,
                        contentDescription = stringResource(R.string.mock_like),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.ThumbDown,
                        contentDescription = stringResource(R.string.mock_dislike),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.mock_share),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = stringResource(R.string.mock_save),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.MoreHoriz,
                        contentDescription = stringResource(R.string.mock_more_options),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Translucent Comments Preview Card (lit from behind by AmbientBackdropView)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0x16FFFFFF),
            border = BorderStroke(1.dp, Color(0x24FFFFFF)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.mock_comments_title),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.mock_comments_count),
                        color = Color(0xAAFFFFFF),
                        fontSize = 12.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(0x28FFFFFF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "A",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.mock_comment_text),
                        color = Color(0xDDFFFFFF),
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

private data class UpNextItem(
    val rawResId: Int,
    val titleRes: Int,
    val metaRes: Int,
    val duration: String,
    val tintTop: Color,
    val tintBottom: Color
)

@Composable
fun SuggestedVideosFeed(
    activeBundledResId: Int?,
    onSelectVideo: (rawResId: Int, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        UpNextItem(R.raw.demo_oled, R.string.feed_item_1_title, R.string.feed_item_1_meta, "0:06", Color(0x2838BDF8), Color(0x140F172A)),
        UpNextItem(R.raw.demo_letterbox, R.string.feed_item_2_title, R.string.feed_item_2_meta, "0:06", Color(0x28A855F7), Color(0x141E1B4B)),
        UpNextItem(R.raw.demo_flicker, R.string.feed_item_3_title, R.string.feed_item_3_meta, "0:06", Color(0x2834D399), Color(0x14064E3B)),
        UpNextItem(R.raw.sample_ambient, R.string.feed_item_4_title, R.string.feed_item_4_meta, "0:10", Color(0x28FB923C), Color(0x14431407))
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Text(
            text = stringResource(R.string.feed_up_next_header),
            color = Color(0x88FFFFFF),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )

        items.forEach { item ->
            val isSelected = activeBundledResId == item.rawResId
            val titleText = stringResource(item.titleRes)
            Surface(
                onClick = { onSelectVideo(item.rawResId, titleText) },
                shape = RoundedCornerShape(16.dp),
                color = if (isSelected) Color(0x24FFFFFF) else Color(0x12FFFFFF),
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) Color(0x99FFFFFF) else Color(0x1EFFFFFF)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                ) {
                    // Minimal translucent 16:9 thumbnail placeholder
                    Box(
                        modifier = Modifier
                            .width(116.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(item.tintTop, item.tintBottom)))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = if (isSelected) Color.White else Color(0x66FFFFFF),
                            modifier = Modifier
                                .size(22.dp)
                                .align(Alignment.Center)
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xAA000000),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                        ) {
                            Text(
                                text = item.duration,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = titleText,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            lineHeight = 18.sp,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(item.metaRes),
                            color = Color(0x99FFFFFF),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}