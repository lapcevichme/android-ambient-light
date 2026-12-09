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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

internal fun isNumericOrCameraId(name: String): Boolean {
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
