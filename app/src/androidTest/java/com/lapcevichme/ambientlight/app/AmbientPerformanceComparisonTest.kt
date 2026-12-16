package com.lapcevichme.ambientlight.app

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * On-device performance comparison using Window.OnFrameMetricsAvailableListener and process CPU time:
 * Ambient OFF vs Ambient ON (blur=0) vs Ambient ON (blur=30).
 */
@RunWith(AndroidJUnit4::class)
class AmbientPerformanceComparisonTest {

    private var activity: AmbientVideoE2eActivity? = null
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @After
    fun tearDown() {
        activity?.finish()
        activity = null
    }

    @Test
    fun compareAmbientOffVsOnFrameAndCpuCost() {
        val intent = Intent(instrumentation.targetContext, AmbientVideoE2eActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(AmbientVideoE2eActivity.EXTRA_APP_PACKAGE, instrumentation.targetContext.packageName)
        }
        val act = instrumentation.startActivitySync(intent) as AmbientVideoE2eActivity
        activity = act

        // Wait for ExoPlayer to warm up
        val deadline = SystemClock.uptimeMillis() + 10_000L
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            instrumentation.runOnMainSync {
                ready = act.exoPlayer.playbackState == Player.STATE_READY && act.backdropView.framesProcessed >= 10
            }
            if (ready) break
            SystemClock.sleep(50)
        }

        val metricsThread = HandlerThread("FrameMetricsCollector").apply { start() }
        val metricsHandler = Handler(metricsThread.looper)

        try {
            val offStats = measureMode(act, metricsHandler, "AMBIENT OFF", enabled = false, blur = 0f)
            val onNoBlurStats = measureMode(act, metricsHandler, "AMBIENT ON (blur=0)", enabled = true, blur = 0f)
            val onBlurStats = measureMode(act, metricsHandler, "AMBIENT ON (blur=30)", enabled = true, blur = 30f)

            val report = buildString {
                appendLine("=== Ambient Performance Comparison (Pixel 8) ===")
                appendLine(offStats.format())
                appendLine(onNoBlurStats.format())
                appendLine(onBlurStats.format())
                appendLine("--- Delta vs AMBIENT OFF ---")
                appendLine(
                    "ON(blur=0)  vs OFF: total p50 ${signed(onNoBlurStats.totalP50 - offStats.totalP50)}ms, " +
                        "GPU p50 ${signed(onNoBlurStats.gpuP50 - offStats.gpuP50)}ms, " +
                        "CPU ${signed(onNoBlurStats.cpuPct - offStats.cpuPct)}% of 1 core"
                )
                appendLine(
                    "ON(blur=30) vs OFF: total p50 ${signed(onBlurStats.totalP50 - offStats.totalP50)}ms, " +
                        "GPU p50 ${signed(onBlurStats.gpuP50 - offStats.gpuP50)}ms, " +
                        "CPU ${signed(onBlurStats.cpuPct - offStats.cpuPct)}% of 1 core"
                )
            }
            Log.i(TAG, report)

            // Sanity assertions: frames were actually collected and p50 stays well within 60fps budget (16.67ms)
            assertTrue("No frames collected for OFF", offStats.frames >= 20)
            assertTrue("No frames collected for ON (blur=30)", onBlurStats.frames >= 20)
            assertTrue(
                "Ambient ON (blur=30) p50 frame time exceeded 16.67ms:\n$report",
                onBlurStats.totalP50 < 16.67
            )
        } finally {
            metricsThread.quitSafely()
        }
    }

    private fun measureMode(
        act: AmbientVideoE2eActivity,
        handler: Handler,
        name: String,
        enabled: Boolean,
        blur: Float
    ): ModeStats {
        instrumentation.runOnMainSync {
            act.backdropView.config = act.backdropView.config.copy {
                isEnabled = enabled
                this.blur = blur
                flickerReduction = 10
                detectLetterbox = true
            }
            act.exoPlayer.seekTo(0L)
            act.exoPlayer.play()
        }
        // Warmup so JIT, RenderEffect shader cache, and clocks settle
        SystemClock.sleep(1_200L)

        val totalMs = Collections.synchronizedList(ArrayList<Double>(256))
        val uiMs = Collections.synchronizedList(ArrayList<Double>(256))
        val gpuMs = Collections.synchronizedList(ArrayList<Double>(256))

        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0
            val ui = (
                metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
                    metrics.getMetric(FrameMetrics.ANIMATION_DURATION) +
                    metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
                    metrics.getMetric(FrameMetrics.DRAW_DURATION)
                ) / 1_000_000.0
            val gpu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                metrics.getMetric(FrameMetrics.GPU_DURATION) / 1_000_000.0
            } else {
                metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) / 1_000_000.0
            }
            if (total > 0.0 && total < 500.0) {
                totalMs.add(total)
                uiMs.add(ui)
                gpuMs.add(gpu.coerceAtLeast(0.0))
            }
        }

        val wallStartMs = SystemClock.uptimeMillis()
        val cpuStartMs = Process.getElapsedCpuTime()
        instrumentation.runOnMainSync {
            act.window.addOnFrameMetricsAvailableListener(listener, handler)
        }

        SystemClock.sleep(MEASURE_DURATION_MS)

        instrumentation.runOnMainSync {
            act.window.removeOnFrameMetricsAvailableListener(listener)
        }
        val cpuDeltaMs = Process.getElapsedCpuTime() - cpuStartMs
        val wallDeltaMs = (SystemClock.uptimeMillis() - wallStartMs).coerceAtLeast(1L)

        val totals = synchronized(totalMs) { totalMs.sorted() }
        val uis = synchronized(uiMs) { uiMs.sorted() }
        val gpus = synchronized(gpuMs) { gpuMs.sorted() }

        val jank60 = if (totals.isEmpty()) 0.0 else totals.count { it > 16.67 } * 100.0 / totals.size
        val jank120 = if (totals.isEmpty()) 0.0 else totals.count { it > 8.33 } * 100.0 / totals.size

        return ModeStats(
            name = name,
            frames = totals.size,
            totalP50 = percentile(totals, 0.50),
            totalP90 = percentile(totals, 0.90),
            totalP95 = percentile(totals, 0.95),
            uiP50 = percentile(uis, 0.50),
            gpuP50 = percentile(gpus, 0.50),
            gpuP95 = percentile(gpus, 0.95),
            jank60Pct = jank60,
            jank120Pct = jank120,
            cpuPct = cpuDeltaMs * 100.0 / wallDeltaMs
        )
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    private fun signed(v: Double): String = if (v >= 0) "+${"%.2f".format(v)}" else "${"%.2f".format(v)}"

    private data class ModeStats(
        val name: String,
        val frames: Int,
        val totalP50: Double,
        val totalP90: Double,
        val totalP95: Double,
        val uiP50: Double,
        val gpuP50: Double,
        val gpuP95: Double,
        val jank60Pct: Double,
        val jank120Pct: Double,
        val cpuPct: Double
    ) {
        fun format(): String =
            "${name.padEnd(21)} | frames=${frames.toString().padStart(3)} | " +
                "total p50/p90/p95=${"%.2f".format(totalP50)}/${"%.2f".format(totalP90)}/${"%.2f".format(totalP95)}ms | " +
                "UI p50=${"%.2f".format(uiP50)}ms | GPU p50/p95=${"%.2f".format(gpuP50)}/${"%.2f".format(gpuP95)}ms | " +
                "jank(60/120)=${"%.1f".format(jank60Pct)}%/${"%.1f".format(jank120Pct)}% | " +
                "CPU=${"%.1f".format(cpuPct)}% (1 core)"
    }

    private companion object {
        const val TAG = "AmbientPerf"
        const val MEASURE_DURATION_MS = 4_000L
    }
}
