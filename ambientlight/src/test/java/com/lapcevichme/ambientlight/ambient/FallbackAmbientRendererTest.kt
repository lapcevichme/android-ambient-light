package com.lapcevichme.ambientlight.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackAmbientRendererTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun alpha(c: Int): Int = (c ushr 24) and 0xFF
    private fun red(c: Int): Int = (c ushr 16) and 0xFF
    private fun green(c: Int): Int = (c ushr 8) and 0xFF
    private fun blue(c: Int): Int = c and 0xFF

    private fun defaultParams(
        blur: Float = 0f,
        isDirectionalBlurEnabled: Boolean = false,
        directionalBlurStrength: Float = 0f,
        isFullCropEnabled: Boolean = false,
        directionTop: Boolean = true,
        directionRight: Boolean = true,
        directionBottom: Boolean = true,
        directionLeft: Boolean = true
    ) = FallbackAmbientRenderer.RenderParams(
        spreadLimit = 0.40f,
        edgeSize = 0.12f,
        fadeStart = 0.15f,
        fadeCurve = 35f,
        blur = blur,
        directionalBlurStrength = directionalBlurStrength,
        isDirectionalBlurEnabled = isDirectionalBlurEnabled,
        isFullCropEnabled = isFullCropEnabled,
        directionTop = directionTop,
        directionRight = directionRight,
        directionBottom = directionBottom,
        directionLeft = directionLeft,
        contrast = 1.0f,
        vibrance = 0.0f,
        brightness = 1.0f
    )

    @Test
    fun computeBlurPasses_scalesForLegacyAndDirectionalModes() {
        assertEquals(2, FallbackAmbientRenderer.computeBlurPasses(30f, false, hasRenderEffectBlur = true))
        assertEquals(1, FallbackAmbientRenderer.computeBlurPasses(30f, true, hasRenderEffectBlur = true))
        assertEquals(0, FallbackAmbientRenderer.computeBlurPasses(0f, false, hasRenderEffectBlur = false))
        assertEquals(2, FallbackAmbientRenderer.computeBlurPasses(30f, false, hasRenderEffectBlur = false))
        assertEquals(6, FallbackAmbientRenderer.computeBlurPasses(120f, false, hasRenderEffectBlur = false))
        assertEquals(1, FallbackAmbientRenderer.computeBlurPasses(30f, true, hasRenderEffectBlur = false))
        assertEquals(2, FallbackAmbientRenderer.computeBlurPasses(90f, true, hasRenderEffectBlur = false))
    }

    @Test
    fun lerpArgb_preservesColorWithoutDarkeningWhenBlendingWithTransparent() {
        val solidRed = argb(200, 240, 20, 20)
        val transparent = 0

        val mid = FallbackAmbientRenderer.lerpArgb(solidRed, transparent, 0.5f)

        // Alpha halves, but RGB stays red (no premultiplied dark halo)
        assertEquals(100, alpha(mid))
        assertEquals(240, red(mid))
        assertEquals(20, green(mid))
        assertEquals(20, blue(mid))
    }

    @Test
    fun fastBoxBlur_preservesRgbAgainstTransparentNeighbors() {
        val w = 3
        val h = 3
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        // Single bright green pixel in the center surrounded by transparent zeros
        pixels[4] = argb(255, 0, 240, 0)

        FallbackAmbientRenderer.fastBoxBlur(pixels, temp, w, h)

        val center = pixels[4]
        assertTrue("Center should remain visible", alpha(center) > 0)
        assertEquals(0, red(center))
        assertEquals(240, green(center))
        assertEquals(0, blue(center))
    }

    @Test
    fun renderPixels_respectsDirectionMasking() {
        val fw = 16
        val fh = 16
        val frame = IntArray(fw * fh) { argb(255, 255, 100, 50) }
        val bw = 16
        val bh = 16
        val out = IntArray(bw * bh)
        val tmp = IntArray(bw * bh)

        FallbackAmbientRenderer.renderPixels(
            outPixels = out,
            tempPixels = tmp,
            bw = bw,
            bh = bh,
            framePixels = frame,
            fw = fw,
            fh = fh,
            dstLeft = 0f,
            dstTop = 0f,
            dstWidth = 160f,
            dstHeight = 160f,
            playerLeft = 40f,
            playerTop = 40f,
            playerRight = 120f,
            playerBottom = 120f,
            crop = CropBounds(),
            params = defaultParams(directionTop = false, directionBottom = true),
            hasRenderEffectBlur = false
        )

        // Top row (fy < 40) must be completely transparent
        for (bx in 0 until bw) {
            assertEquals("Top pixel ($bx, 0) should be masked", 0, out[bx])
        }
        // Row just below player (fy = 125) in center X must have glow
        val belowIdx = 12 * bw + 8
        assertTrue("Bottom glow should be visible", alpha(out[belowIdx]) > 0)
        assertEquals(255, red(out[belowIdx]))
    }

    @Test
    fun projectFallback_directionalBlurAveragesInwardAlongRay() {
        val fw = 32
        val fh = 32
        // Top half of frame is pure red, bottom half is pure blue
        val frame = IntArray(fw * fh) { idx ->
            val y = idx / fw
            if (y < fh / 2) argb(255, 255, 0, 0) else argb(255, 0, 0, 255)
        }

        // Sample just outside the top edge with strong directional blur so inward taps cross into both halves
        val px = FallbackAmbientRenderer.projectFallback(
            framePixels = frame,
            fw = fw,
            fh = fh,
            fx = 50f,
            fy = 5f,
            playerLeft = 0f,
            playerTop = 20f,
            playerWidth = 100f,
            playerHeight = 100f,
            cropL = 0f,
            cropT = 0f,
            cropR = 0f,
            cropB = 0f,
            stepPx = 10f,
            maxDistPx = 50f,
            fadeStart = 0.15f,
            fadeCurve = 35f,
            dirBlurStrength = 2.0f
        )

        assertTrue("Expected non-zero alpha outside top edge", alpha(px) > 0)
        assertTrue("Expected red contribution near top edge, got ${red(px)}", red(px) > 0)
    }

    @Test
    fun renderPixels_fullCropProjectsActiveContentIntoLetterboxArea() {
        val fw = 16
        val fh = 16
        // Top & bottom 25% are black bars; middle 50% is bright magenta
        val frame = IntArray(fw * fh) { idx ->
            val y = idx / fw
            if (y < 4 || y >= 12) argb(255, 0, 0, 0) else argb(255, 240, 0, 240)
        }
        val bw = 16
        val bh = 16
        val out = IntArray(bw * bh)
        val tmp = IntArray(bw * bh)

        FallbackAmbientRenderer.renderPixels(
            outPixels = out,
            tempPixels = tmp,
            bw = bw,
            bh = bh,
            framePixels = frame,
            fw = fw,
            fh = fh,
            dstLeft = 0f,
            dstTop = 0f,
            dstWidth = 160f,
            dstHeight = 160f,
            playerLeft = 20f,
            playerTop = 20f,
            playerRight = 140f,
            playerBottom = 140f,
            crop = CropBounds(top = 0.25f, bottom = 0.25f),
            params = defaultParams(isFullCropEnabled = true),
            hasRenderEffectBlur = false
        )

        // Corner/side cell inside the top letterbox band should get magenta glow, not black
        val cornerIdx = 3 * bw + 1
        assertTrue("Expected glow in top-left corner", alpha(out[cornerIdx]) > 0)
        assertEquals(240, red(out[cornerIdx]))
        assertEquals(240, blue(out[cornerIdx]))
    }

    @Test
    fun renderPixels_oledModeSuppressesNearBlackPerPixelAndPreservesBrightSide() {
        val fw = 16
        val fh = 16
        // Left half near-black (V < 0.055), right half deep saturated blue (V ~ 0.71)
        val frame = IntArray(fw * fh) { idx ->
            val x = idx % fw
            if (x < fw / 2) argb(255, 5, 5, 5) else argb(255, 0, 0, 180)
        }
        val bw = 16
        val bh = 16
        val out = IntArray(bw * bh)
        val tmp = IntArray(bw * bh)

        FallbackAmbientRenderer.renderPixels(
            outPixels = out,
            tempPixels = tmp,
            bw = bw,
            bh = bh,
            framePixels = frame,
            fw = fw,
            fh = fh,
            dstLeft = 0f,
            dstTop = 0f,
            dstWidth = 160f,
            dstHeight = 160f,
            playerLeft = 40f,
            playerTop = 40f,
            playerRight = 120f,
            playerBottom = 120f,
            crop = CropBounds(),
            params = defaultParams().apply { isOledMode = true },
            hasRenderEffectBlur = false
        )

        // Left glow (fx = 35, fy = 85) samples near-black -> fully suppressed to 0
        val leftGlow = out[8 * bw + 3]
        assertEquals("Near-black side should be suppressed to transparent", 0, alpha(leftGlow))

        // Right glow (fx = 125, fy = 85) samples deep blue -> preserved at full blue
        val rightGlow = out[8 * bw + 12]
        assertTrue("Deep blue side should remain visible", alpha(rightGlow) > 200)
        assertEquals(180, blue(rightGlow))
    }

    @Test
    fun renderPixels_handlesNonFiniteParamsWithoutCrashing() {
        val fw = 16
        val fh = 16
        val frame = IntArray(fw * fh) { argb(255, 200, 120, 40) }
        val bw = 16
        val bh = 16
        val out = IntArray(bw * bh)
        val tmp = IntArray(bw * bh)

        val badParams = FallbackAmbientRenderer.RenderParams(
            spreadLimit = Float.NaN,
            edgeSize = Float.NaN,
            fadeStart = Float.NaN,
            fadeCurve = Float.POSITIVE_INFINITY,
            blur = Float.NaN,
            directionalBlurStrength = Float.NaN
        )

        assertEquals(0, FallbackAmbientRenderer.computeBlurPasses(Float.NaN, false, hasRenderEffectBlur = false))
        FallbackAmbientRenderer.renderPixels(
            outPixels = out,
            tempPixels = tmp,
            bw = bw,
            bh = bh,
            framePixels = frame,
            fw = fw,
            fh = fh,
            dstLeft = 0f,
            dstTop = 0f,
            dstWidth = 160f,
            dstHeight = 160f,
            playerLeft = 40f,
            playerTop = 40f,
            playerRight = 120f,
            playerBottom = 120f,
            crop = CropBounds(),
            params = badParams,
            hasRenderEffectBlur = false
        )

        // Center inside player rect should still sample cleanly
        val center = out[8 * bw + 8]
        assertEquals(200, red(center))
        assertEquals(120, green(center))
        assertEquals(40, blue(center))
    }
}
