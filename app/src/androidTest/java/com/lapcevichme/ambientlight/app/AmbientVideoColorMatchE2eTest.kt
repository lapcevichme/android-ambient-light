package com.lapcevichme.ambientlight.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * End-to-end on-device test comparing actual SurfaceFlinger pixels of ExoPlayer's TextureView
 * against both TextureView.getBitmap() and the rendered AmbientBackdropView rays.
 */
@RunWith(AndroidJUnit4::class)
class AmbientVideoColorMatchE2eTest {

    private var activity: AmbientVideoE2eActivity? = null
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @After
    fun tearDown() {
        activity?.finish()
        activity = null
    }

    @Test
    fun textureViewGetBitmapAndAmbientRaysMatchVideoLuminance() {
        val args = InstrumentationRegistry.getArguments()
        val videoPath = args.getString("videoPath")
        val seekMs = args.getString("seekMs")?.toLongOrNull() ?: 1500L
        runColorMatchCheck(
            label = if (videoPath.isNullOrBlank()) "SDR_SAMPLE" else "CUSTOM_VIDEO",
            videoPath = videoPath,
            videoUri = null,
            seekMs = seekMs
        )
    }

    @Test
    fun hdrHlgVideoGetBitmapAndAmbientRaysMatchVideoLuminance() {
        val testPkg = instrumentation.context.packageName
        val hdrResId = instrumentation.context.resources.getIdentifier("sample_hdr_hlg", "raw", testPkg)
        assertTrue("sample_hdr_hlg.mp4 raw resource not found in $testPkg", hdrResId != 0)
        runColorMatchCheck(
            label = "HDR_HLG_10BIT",
            videoPath = null,
            videoUri = "android.resource://$testPkg/$hdrResId",
            seekMs = 500L
        )
    }

    private fun runColorMatchCheck(
        label: String,
        videoPath: String?,
        videoUri: String?,
        seekMs: Long
    ) {
        val intent = Intent(instrumentation.targetContext, AmbientVideoE2eActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(AmbientVideoE2eActivity.EXTRA_APP_PACKAGE, instrumentation.targetContext.packageName)
            if (!videoPath.isNullOrBlank()) {
                putExtra(AmbientVideoE2eActivity.EXTRA_VIDEO_PATH, videoPath)
            }
            if (!videoUri.isNullOrBlank()) {
                putExtra(AmbientVideoE2eActivity.EXTRA_VIDEO_URI, videoUri)
            }
        }
        val act = instrumentation.startActivitySync(intent) as AmbientVideoE2eActivity
        activity = act
        waitForPlaybackFrames(act)

        // Seek to a colorful frame, let several frames render, then pause for a deterministic snapshot
        val framesBeforeSeek = readFramesProcessed(act)
        instrumentation.runOnMainSync {
            act.exoPlayer.seekTo(seekMs)
            act.exoPlayer.play()
        }
        waitUntil(timeoutMs = 8_000L, reason = "[$label] seeked frames did not render") {
            readFramesProcessed(act) >= framesBeforeSeek + 4
        }
        instrumentation.runOnMainSync {
            act.exoPlayer.pause()
        }
        waitForNextFrames(4)

        // Capture TextureView.getBitmap(128, 72) — the exact input fed into AmbientBackdropView
        var capturedBitmap: Bitmap? = null
        val videoLoc = IntArray(2)
        var videoW = 0
        var videoH = 0
        var edgeSize = 0.12f
        val expectedFrames = readFramesProcessed(act) + 1
        instrumentation.runOnMainSync {
            capturedBitmap = act.textureView.getBitmap(128, 72)
            act.textureView.getLocationOnScreen(videoLoc)
            videoW = act.textureView.width
            videoH = act.textureView.height
            edgeSize = act.backdropView.config.edgeSize
            capturedBitmap?.let { act.backdropView.submitFrame(it) }
        }
        if (capturedBitmap != null) {
            waitUntil(timeoutMs = 3_000L, reason = "[$label] submitted frame was not processed") {
                readFramesProcessed(act) >= expectedFrames
            }
        }
        waitForNextFrames(4)

        val getBitmap = capturedBitmap
        assertNotNull("[$label] TextureView.getBitmap() returned null", getBitmap)
        val screen = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("[$label] UiAutomation.takeScreenshot() returned null", screen)

        try {
            val left = videoLoc[0]
            val top = videoLoc[1]
            val right = left + videoW
            val bottom = top + videoH

            // 1. Pure center comparison: Screen TextureView vs TextureView.getBitmap()
            val screenCenter = averageRect(
                screen!!,
                left + videoW / 4,
                top + videoH / 4,
                left + (videoW * 3) / 4,
                top + (videoH * 3) / 4
            )
            val bitmapCenter = averageRect(
                getBitmap!!,
                getBitmap.width / 4,
                getBitmap.height / 4,
                (getBitmap.width * 3) / 4,
                (getBitmap.height * 3) / 4
            )

            // 2. Projected border comparison: compare each ray band against the exact video pixels
            //    that Kroos' projector maps to it (q = offsetPx / (halfPx + level * stepPx)).
            val xStart = left + videoW / 3
            val xEnd = left + (videoW * 2) / 3
            val yStart = top + videoH / 3
            val yEnd = top + (videoH * 2) / 3

            val sides = listOf(
                measureProjectedSide("top", screen, left, top, videoW, videoH, edgeSize, xStart, top - 14, xEnd, top - 6),
                measureProjectedSide("bottom", screen, left, top, videoW, videoH, edgeSize, xStart, bottom + 6, xEnd, bottom + 14),
                measureProjectedSide("left", screen, left, top, videoW, videoH, edgeSize, left - 14, yStart, left - 6, yEnd),
                measureProjectedSide("right", screen, left, top, videoW, videoH, edgeSize, right + 6, yStart, right + 14, yEnd)
            )

            val report = buildString {
                appendLine("=== Ambient E2E Color Match Report [$label] ===")
                appendLine(
                    "CENTER: screenVideo=$screenCenter vs getBitmap=$bitmapCenter " +
                        "| ΔLum=${"%.2f".format(bitmapCenter.lum - screenCenter.lum)} " +
                        "(ΔR=${"%.1f".format(bitmapCenter.r - screenCenter.r)}, " +
                        "ΔG=${"%.1f".format(bitmapCenter.g - screenCenter.g)}, " +
                        "ΔB=${"%.1f".format(bitmapCenter.b - screenCenter.b)})"
                )
                for (s in sides) {
                    appendLine(
                        "EDGE ${s.name.uppercase()}: video=${s.video} vs ray=${s.ray} " +
                            "| ΔLum=${"%.2f".format(s.ray.lum - s.video.lum)}"
                    )
                }
            }
            Log.i(TAG, report)

            val centerLumDiff = abs(bitmapCenter.lum - screenCenter.lum)
            assertTrue(
                "[$label] TextureView.getBitmap() luminance diverges from on-screen video by ${"%.2f".format(centerLumDiff)}:\n$report",
                centerLumDiff <= MAX_CENTER_LUM_DIFF
            )

            // Check that rendered rays outside the video match the projected video pixels
            for (s in sides) {
                val edgeLumDiff = abs(s.ray.lum - s.video.lum)
                assertTrue(
                    "[$label] Ambient ray on ${s.name} diverges from video edge by ${"%.2f".format(edgeLumDiff)}:\n$report",
                    edgeLumDiff <= MAX_EDGE_LUM_DIFF
                )
            }
        } finally {
            getBitmap?.recycle()
            screen?.recycle()
        }
    }

    private data class AvgRgb(val r: Double, val g: Double, val b: Double) {
        val lum: Double get() = 0.2126 * r + 0.7152 * g + 0.0722 * b
        override fun toString(): String =
            "RGB(${"%.1f".format(r)}, ${"%.1f".format(g)}, ${"%.1f".format(b)}, Y=${"%.1f".format(lum)})"
    }

    private data class SideMeasurement(val name: String, val video: AvgRgb, val ray: AvgRgb)

    private fun measureProjectedSide(
        name: String,
        screen: Bitmap,
        videoLeft: Int,
        videoTop: Int,
        videoW: Int,
        videoH: Int,
        edgeSize: Float,
        rayX0: Int,
        rayY0: Int,
        rayX1: Int,
        rayY1: Int
    ): SideMeasurement {
        val sx0 = rayX0.coerceIn(0, screen.width - 1)
        val sy0 = rayY0.coerceIn(0, screen.height - 1)
        val sx1 = rayX1.coerceIn(sx0 + 1, screen.width)
        val sy1 = rayY1.coerceIn(sy0 + 1, screen.height)

        val halfW = videoW * 0.5
        val halfH = videoH * 0.5
        val cx = videoLeft + halfW
        val cy = videoTop + halfH
        val stepPx = maxOf(edgeSize * maxOf(halfW, halfH), 1.0)

        var rayR = 0L; var rayG = 0L; var rayB = 0L
        var vidR = 0L; var vidG = 0L; var vidB = 0L
        var count = 0L

        for (y in sy0 until sy1) {
            for (x in sx0 until sx1) {
                val rp = screen.getPixel(x, y)
                rayR += Color.red(rp)
                rayG += Color.green(rp)
                rayB += Color.blue(rp)

                val offX = x - cx
                val offY = y - cy
                val growPx = maxOf(abs(offX) - halfW, abs(offY) - halfH)
                val level = growPx / stepPx + 0.5
                val qx = (offX / (halfW + level * stepPx)).coerceIn(-1.0, 1.0)
                val qy = (offY / (halfH + level * stepPx)).coerceIn(-1.0, 1.0)
                val vx = (cx + qx * halfW).toInt().coerceIn(videoLeft, videoLeft + videoW - 1)
                val vy = (cy + qy * halfH).toInt().coerceIn(videoTop, videoTop + videoH - 1)

                val vp = screen.getPixel(vx, vy)
                vidR += Color.red(vp)
                vidG += Color.green(vp)
                vidB += Color.blue(vp)
                count++
            }
        }
        return SideMeasurement(
            name = name,
            video = AvgRgb(vidR.toDouble() / count, vidG.toDouble() / count, vidB.toDouble() / count),
            ray = AvgRgb(rayR.toDouble() / count, rayG.toDouble() / count, rayB.toDouble() / count)
        )
    }

    private fun averageRect(bitmap: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int): AvgRgb {
        val sx0 = x0.coerceIn(0, bitmap.width - 1)
        val sy0 = y0.coerceIn(0, bitmap.height - 1)
        val sx1 = x1.coerceIn(sx0 + 1, bitmap.width)
        val sy1 = y1.coerceIn(sy0 + 1, bitmap.height)
        var sr = 0L
        var sg = 0L
        var sb = 0L
        var count = 0L
        for (y in sy0 until sy1) {
            for (x in sx0 until sx1) {
                val p = bitmap.getPixel(x, y)
                sr += Color.red(p)
                sg += Color.green(p)
                sb += Color.blue(p)
                count++
            }
        }
        return AvgRgb(sr.toDouble() / count, sg.toDouble() / count, sb.toDouble() / count)
    }

    private fun waitForPlaybackFrames(act: AmbientVideoE2eActivity) {
        waitUntil(timeoutMs = 10_000L, reason = "ExoPlayer did not reach STATE_READY with frames") {
            var ready = false
            instrumentation.runOnMainSync {
                ready = act.exoPlayer.playbackState == Player.STATE_READY &&
                    act.backdropView.framesProcessed >= 5 &&
                    act.textureView.width > 0
            }
            ready
        }
    }

    private fun readFramesProcessed(act: AmbientVideoE2eActivity): Long {
        var count = 0L
        instrumentation.runOnMainSync {
            count = act.backdropView.framesProcessed
        }
        return count
    }

    private fun waitUntil(timeoutMs: Long, reason: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(50)
        }
        assertTrue("Timeout: $reason", predicate())
    }

    private fun waitForNextFrames(count: Int = 3) {
        repeat(count) {
            val latch = CountDownLatch(1)
            instrumentation.runOnMainSync {
                Choreographer.getInstance().postFrameCallback { latch.countDown() }
            }
            assertTrue("Frame callback timed out", latch.await(3, TimeUnit.SECONDS))
        }
    }

    private companion object {
        const val TAG = "AmbientE2E"
        const val MAX_CENTER_LUM_DIFF = 8.0
        const val MAX_EDGE_LUM_DIFF = 12.0
    }
}
