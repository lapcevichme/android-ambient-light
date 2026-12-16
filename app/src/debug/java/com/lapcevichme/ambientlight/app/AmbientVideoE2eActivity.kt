package com.lapcevichme.ambientlight.app

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.lapcevichme.ambientlight.AmbientBackdropView
import io.github.lapcevichme.ambientlight.AmbientConfig
import io.github.lapcevichme.ambientlight.InterceptingTextureView
import java.io.File

class AmbientVideoE2eActivity : Activity() {

    lateinit var backdropView: AmbientBackdropView
        private set
    lateinit var textureView: InterceptingTextureView
        private set
    lateinit var exoPlayer: ExoPlayer
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        backdropView = AmbientBackdropView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            applyConfig(
                AmbientConfig {
                    isEnabled = true
                    blur = 0f
                    brightness = 1.0f
                    contrast = 1.0f
                    vibrance = 0.0f
                    spreadLimit = 0.55f
                    fadeStart = 0.25f
                    fadeCurve = 35f
                    flickerReduction = 0
                    isOledMode = false
                    detectLetterbox = false
                }
            )
        }

        val dm = resources.displayMetrics
        val videoW = (minOf(dm.widthPixels, dm.heightPixels) * 0.62f).toInt()
        val videoH = (videoW * 9f / 16f).toInt()

        textureView = InterceptingTextureView(this).apply {
            layoutParams = FrameLayout.LayoutParams(videoW, videoH, Gravity.CENTER)
        }

        root.addView(backdropView)
        root.addView(textureView)
        setContentView(root)

        backdropView.attachTextureView(textureView)

        exoPlayer = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            playWhenReady = true
            setVideoTextureView(textureView)
            val videoUriString = intent.getStringExtra(EXTRA_VIDEO_URI)
            val videoPath = intent.getStringExtra(EXTRA_VIDEO_PATH)
            val uri: Uri = when {
                !videoUriString.isNullOrBlank() -> videoUriString.toUri()
                !videoPath.isNullOrBlank() -> Uri.fromFile(File(videoPath))
                else -> {
                    val appPkg = intent.getStringExtra(EXTRA_APP_PACKAGE) ?: packageName
                    "android.resource://$appPkg/${R.raw.sample_ambient}".toUri()
                }
            }
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }

    override fun onDestroy() {
        backdropView.detachTextureView()
        if (::exoPlayer.isInitialized) {
            exoPlayer.release()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_APP_PACKAGE = "extra_app_package"
        const val EXTRA_VIDEO_PATH = "extra_video_path"
        const val EXTRA_VIDEO_URI = "extra_video_uri"
    }
}
