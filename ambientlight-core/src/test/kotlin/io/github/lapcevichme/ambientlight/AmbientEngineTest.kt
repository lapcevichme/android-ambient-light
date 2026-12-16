package io.github.lapcevichme.ambientlight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AmbientEngineTest {

    private class FakeFrameSource : AmbientFrameSource {
        var attachedSink: AmbientFrameSink? = null
        var attachCount = 0
        var detachCount = 0
        var pausedStates = mutableListOf<Boolean>()
        var lastCrop: AmbientCropBounds? = null
        var lastApplyViewClip: Boolean? = null

        override fun attach(sink: AmbientFrameSink) {
            attachedSink = sink
            attachCount++
        }

        override fun detach() {
            attachedSink = null
            detachCount++
        }

        override fun setPaused(paused: Boolean) {
            pausedStates.add(paused)
        }

        override fun onCropChanged(crop: AmbientCropBounds, applyViewClip: Boolean) {
            lastCrop = crop
            lastApplyViewClip = applyViewClip
        }
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun pixelProcessingRunsOnWorkerAndDispatchesCallbacksOnMain() {
        val workerExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "TestWorker") }
        val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "TestMain") }
        try {
            val frameReadyThread = AtomicReference<String>()
            val colorThread = AtomicReference<String>()
            val reportedColor = AtomicReference<Int?>()
            val frameReadyCount = AtomicInteger(0)

            val engine = AmbientEngine(
                initialConfig = AmbientConfig.Default,
                workerDispatcherOverride = { workerExecutor.execute(it) },
                mainDispatcherOverride = { mainExecutor.execute(it) },
            )
            engine.onFrameReady = {
                frameReadyThread.set(Thread.currentThread().name)
                frameReadyCount.incrementAndGet()
            }
            engine.onDominantColorChanged = { color ->
                colorThread.set(Thread.currentThread().name)
                reportedColor.set(color)
            }

            val pixels = IntArray(32 * 18) { rgb(220, 80, 40) }
            engine.submitPixelsForTesting(pixels, 32, 18, timestampMs = 1000L)

            // Flush worker then main queue
            workerExecutor.submit {}.get(2, TimeUnit.SECONDS)
            mainExecutor.submit {}.get(2, TimeUnit.SECONDS)

            assertEquals(1L, engine.framesProcessed)
            assertEquals(1, frameReadyCount.get())
            assertEquals("TestMain", frameReadyThread.get())
            assertEquals("TestMain", colorThread.get())
            assertNotNull(reportedColor.get())
            assertEquals(reportedColor.get(), engine.dominantColor)
            assertEquals(220, (reportedColor.get()!! ushr 16) and 0xFF)

            engine.release()
        } finally {
            workerExecutor.shutdownNow()
            mainExecutor.shutdownNow()
        }
    }

    @Test
    fun sourceLifecycleAttachReplaceDetachPauseAndRelease() {
        val engine = AmbientEngine(
            initialConfig = AmbientConfig.Default,
            workerDispatcherOverride = { it.run() },
            mainDispatcherOverride = { it.run() },
        )
        val sourceA = FakeFrameSource()
        val sourceB = FakeFrameSource()

        engine.attachSource(sourceA)
        assertEquals(1, sourceA.attachCount)
        assertNotNull(sourceA.attachedSink)

        // Re-attaching same source is a no-op
        engine.attachSource(sourceA)
        assertEquals(1, sourceA.attachCount)
        assertEquals(0, sourceA.detachCount)

        // Detaching an unrelated source does not detach sourceA
        engine.detachSource(sourceB)
        assertEquals(0, sourceA.detachCount)

        // Attaching sourceB detaches sourceA
        engine.attachSource(sourceB)
        assertEquals(1, sourceA.detachCount)
        assertNull(sourceA.attachedSink)
        assertEquals(1, sourceB.attachCount)

        // Pause propagates to attached source
        engine.setPaused(true)
        assertEquals(listOf(true), sourceB.pausedStates)

        // New source attached while paused immediately receives paused=true
        val sourceC = FakeFrameSource()
        engine.attachSource(sourceC)
        assertEquals(1, sourceB.detachCount)
        assertEquals(listOf(true), sourceC.pausedStates)

        // Release detaches active source
        engine.release()
        assertEquals(1, sourceC.detachCount)
        assertNull(sourceC.attachedSink)
    }

    @Test
    fun resetClearsStateAndNotifiesListenersAndSource() {
        val engine = AmbientEngine(
            initialConfig = AmbientConfig.Default,
            workerDispatcherOverride = { it.run() },
            mainDispatcherOverride = { it.run() },
        )
        val source = FakeFrameSource()
        engine.attachSource(source)

        var frameReadyCalls = 0
        var lastDetectedCrop: AmbientCropBounds? = null
        engine.onFrameReady = { frameReadyCalls++ }
        engine.onDetectedCropChanged = { lastDetectedCrop = it }

        val pixels = IntArray(32 * 18) { rgb(180, 90, 30) }
        engine.submitPixelsForTesting(pixels, 32, 18, timestampMs = 1000L)
        assertNotNull(engine.dominantColor)
        assertEquals(1, frameReadyCalls)

        engine.reset()
        assertNull(engine.dominantColor)
        assertEquals(AmbientCropBounds.None, engine.detectedCrop)
        assertEquals(AmbientCropBounds.None, lastDetectedCrop)
        assertEquals(AmbientCropBounds.None, source.lastCrop)
        assertEquals(false, source.lastApplyViewClip)
        assertEquals(2, frameReadyCalls)
    }

    @Test
    fun configChangeWhilePausedTriggersReprojectionAndFrameReady() {
        val workerTasks = mutableListOf<Runnable>()
        val mainTasks = mutableListOf<Runnable>()
        val engine = AmbientEngine(
            initialConfig = AmbientConfig.Default,
            workerDispatcherOverride = { workerTasks.add(it) },
            mainDispatcherOverride = { mainTasks.add(it) },
        )

        var frameReadyCalls = 0
        engine.onFrameReady = { frameReadyCalls++ }

        val pixels = IntArray(32 * 18) { rgb(100, 150, 200) }
        engine.submitPixelsForTesting(pixels, 32, 18, timestampMs = 1000L)
        workerTasks.forEach { it.run() }
        workerTasks.clear()
        mainTasks.forEach { it.run() }
        mainTasks.clear()
        assertEquals(1, frameReadyCalls)

        engine.setPaused(true)
        // Multiple rapid config updates should coalesce into a single re-projection runnable
        engine.config = engine.config.copy { brightness = 1.3f }
        engine.config = engine.config.copy { vibrance = 0.4f }
        engine.config = engine.config.copy { blur = 45f }

        workerTasks.forEach { it.run() }
        workerTasks.clear()
        mainTasks.forEach { it.run() }
        mainTasks.clear()

        assertTrue("Expected coalesced re-projection to trigger onFrameReady", frameReadyCalls == 2)
        assertFalse(engine.config.brightness == AmbientConfig.Default.brightness)
    }

    @Test
    fun disablingEngineNotifiesFrameReadyAndSkipsDrawingUntilReenabled() {
        val engine = AmbientEngine(
            initialConfig = AmbientConfig.Default,
            workerDispatcherOverride = { it.run() },
            mainDispatcherOverride = { it.run() },
        )
        var frameReadyCalls = 0
        engine.onFrameReady = { frameReadyCalls++ }

        val pixels = IntArray(32 * 18) { rgb(200, 120, 60) }
        engine.submitPixelsForTesting(pixels, 32, 18, timestampMs = 1000L)
        assertEquals(1, frameReadyCalls)

        engine.config = engine.config.copy { isEnabled = false }
        assertEquals(2, frameReadyCalls)

        // draw() must return immediately when disabled (before touching canvas/viewport)
        val canvas = android.graphics.Canvas()
        engine.draw(canvas, 100, 100)

        // Re-enabling triggers re-projection & frameReady so glow returns cleanly
        engine.config = engine.config.copy { isEnabled = true }
        assertEquals(3, frameReadyCalls)
    }

    @Test
    fun disablingLetterboxWhilePausedClearsDetectedCropAndNotifiesListener() {
        val engine = AmbientEngine(
            initialConfig = AmbientConfig { detectLetterbox = true },
            workerDispatcherOverride = { it.run() },
            mainDispatcherOverride = { it.run() },
        )
        val source = FakeFrameSource()
        engine.attachSource(source)

        val observedCrops = mutableListOf<AmbientCropBounds>()
        engine.onDetectedCropChanged = { observedCrops.add(it) }

        // 128x72 frame with 18px black bars top/bottom (25% letterbox) and bright middle
        val w = 128
        val h = 72
        val pixels = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 18 || y >= h - 18) rgb(0, 0, 0) else rgb(230, 140, 40)
        }
        repeat(15) { i ->
            engine.submitPixelsForTesting(pixels, w, h, timestampMs = 1000L + i * 33L)
        }
        assertFalse("Expected letterbox crop to be detected", engine.detectedCrop.isEmpty)

        // Pause and disable detectLetterbox: re-projection must clear detectedCrop and notify callback + source
        engine.setPaused(true)
        observedCrops.clear()
        source.lastCrop = null
        source.lastApplyViewClip = null
        engine.config = engine.config.copy { detectLetterbox = false }

        assertEquals(AmbientCropBounds.None, engine.detectedCrop)
        assertEquals(listOf(AmbientCropBounds.None), observedCrops)
        assertEquals(AmbientCropBounds.None, source.lastCrop)
        assertEquals(false, source.lastApplyViewClip)
    }

    @Test
    fun updateSourceBoundsDoesNotNotifyFrameReadyWhenDisabled() {
        val engine = AmbientEngine(
            initialConfig = AmbientConfig.Default,
            workerDispatcherOverride = { it.run() },
            mainDispatcherOverride = { it.run() },
        )
        var frameReadyCalls = 0
        engine.onFrameReady = { frameReadyCalls++ }

        val pixels = IntArray(32 * 18) { rgb(120, 180, 220) }
        engine.submitPixelsForTesting(pixels, 32, 18, timestampMs = 1000L)
        assertEquals(1, frameReadyCalls)

        engine.config = engine.config.copy { isEnabled = false }
        assertEquals(2, frameReadyCalls)

        engine.updateSourceBounds(10f, 20f, 300f, 200f)
        engine.updateSourceBounds(15f, 25f, 305f, 205f)
        assertEquals(2, frameReadyCalls)
    }
}
