package com.lapcevichme.ambientlight.ambient

import android.graphics.Bitmap
import android.graphics.Bitmap.createBitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.set
import org.intellij.lang.annotations.Language

/**
 * Interface defining operations for ambient light shader renderers.
 * Decouples views from API 33-specific [RuntimeShader] implementations.
 */
internal interface AmbientShaderDelegate {
    val shader: Shader
    fun updateResolution(width: Float, height: Float)
    fun updateVideoRect(left: Float, top: Float, right: Float, bottom: Float)
    fun updateTexture(bitmap: Bitmap)
    fun updateCrop(bounds: CropBounds)
    fun updateSpreadLimit(limit: Float)
    fun updateEdgeSize(edgeSize: Float)
    fun updateVibrance(vibrance: Float)
    fun updateBrightness(brightness: Float)
    fun updateContrast(contrast: Float)
    fun updateDirections(top: Boolean, right: Boolean, bottom: Boolean, left: Boolean)
    fun updateFadeParams(fadeStart: Float, fadeCurve: Float)
    fun updateOledMode(enabled: Boolean)
    fun updateFullCrop(enabled: Boolean)
    fun updateDirectionalBlur(strength: Float)
}

/**
 * Manages the AGSL runtime shader for localized ambient light radiating from behind the player.
 *
 * Implements:
 * 1. Perimeter sampling: Kroos-style stacked projector copies grown by equal pixel steps (edge size).
 * 2. Letterbox/pillarbox crop: per axis, the projector shrinks to the content for glow crossing the bars.
 * 3. Vibrance boosting in HSV color space and contrast adjustment.
 * 4. Optional anisotropic directional ray blur and per-pixel OLED pure-black cutoff.
 * 5. Radial distance falloff: smoothly dissolves light into the page background.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class AmbientShader : AmbientShaderDelegate {

    @Language("AGSL")
    private val shaderSource = """
        uniform shader videoTexture;
        uniform float2 uResolution;
        uniform float2 uTextureResolution;
        uniform float4 uVideoRect; // Normalized (left, top, right, bottom) of video in backdrop space [0, 1]
        uniform float2 uCropOffset;
        uniform float2 uCropScale;
        uniform float uSpreadLimit;
        uniform float uEdgeSize;
        uniform float uVibrance;
        uniform float uBrightness;
        uniform float uContrast;
        uniform float4 uDirections; // (top, right, bottom, left) [1.0 = enabled, 0.0 = disabled]
        uniform float uFadeStart;
        uniform float uFadeCurve;
        uniform float uOledMode;
        uniform float uFullCrop;
        uniform float uDirectionalBlur;

        // Converts RGB color to HSV representation
        vec3 rgb2hsv(vec3 c) {
            vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
            vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
            vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
            float d = q.x - min(q.w, q.y);
            float e = 1.0e-10;
            return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
        }

        // Converts HSV back to standard RGB
        vec3 hsv2rgb(vec3 c) {
            vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
            vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
            return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
        }

        // Non-linear saturation response curve from Wessel Kroos' projector-webgl.js.
        float saturateValue(float c, float v) {
            float x = c;
            if (v < 0.0) {
                x = 1.0 - c;
            }
            float a = 1.0 + 5.0 * (1.0 - abs(v));
            float y = a * a - x * ((a * a - 1.0) / (a * a)) - (a - x / a) * (a - x / a);
            float d = y - x;
            // Smoothly taper to identity near v = 0 to avoid a discontinuity jump when leaving 0.0
            y = min(1.0, x + d * 5.0 * smoothstep(0.0, 0.15, abs(v)));
            return (v >= 0.0) ? y : (1.0 - y);
        }

        float glowFalloff(float distPx, float maxDistPx) {
            float dist = distPx / maxDistPx;
            if (dist >= 1.0) return 0.0;
            if (dist <= uFadeStart) return 1.0;
            float easing = 16.0 / (max(uFadeCurve, 1.0) * 0.64);
            float fadeProgress = clamp((dist - uFadeStart) / max(1.0 - uFadeStart, 0.001), 0.0, 1.0);
            return 1.0 - pow(fadeProgress, easing);
        }

        // Wessel Kroos' projector (projector-webgl.js multiTexture) for a projector rect given as a crop of
        // the player: stacked copies of the frame, each grown by the same number of pixels on every side.
        // A fragment samples the smallest copy containing it, so rays fan out relative to the projector
        // size rather than radially from the center. Returns the color in rgb and the falloff in alpha.
        half4 project(float2 fragPx, float2 playerMinPx, float2 playerSizePx, float2 cropOffset, float2 cropScale,
                      float stepPx, float maxDistPx) {
            float2 halfPx = max(cropScale * playerSizePx * 0.5, float2(0.5));
            float2 offsetPx = fragPx - (playerMinPx + cropOffset * playerSizePx + halfPx);
            float growPx = max(abs(offsetPx.x) - halfPx.x, abs(offsetPx.y) - halfPx.y);

            float falloff = 1.0;
            if (growPx > 0.0) {
                // Isotropic distance falloff in physical pixels (rounded around corners)
                falloff = glowFalloff(length(max(abs(offsetPx) - halfPx, float2(0.0))), maxDistPx);
                if (falloff <= 0.0) return half4(0.0);
            }
            // Inset by 0.5 texel so bilinear filtering never bleeds black letterbox/pillarbox bars into the edge
            float2 minPx = cropOffset * uTextureResolution + 0.5;
            float2 maxPx = (cropOffset + cropScale) * uTextureResolution - 0.5;
            float2 loPx = min(minPx, maxPx);
            float2 hiPx = max(minPx, maxPx);

            if (uDirectionalBlur > 0.001 && growPx > 0.0) {
                // Anisotropic blur along the ray depth: sample strictly inward (sampleLevel >= baseSteps)
                // so rays stay crisp sideways against adjacent black regions and scale with blur strength.
                half3 acc = half3(0.0);
                float baseSteps = growPx / stepPx;
                float depthSpan = (0.5 + baseSteps * 0.75) * uDirectionalBlur;
                for (int i = 0; i < 7; i++) {
                    float t = float(i) / 6.0;
                    float sampleLevel = baseSteps + 0.15 + t * depthSpan;
                    float2 sq = offsetPx / (halfPx + sampleLevel * stepPx);
                    float2 sp = clamp(mix(minPx, maxPx, clamp(sq, -1.0, 1.0) * 0.5 + 0.5), loPx, hiPx);
                    acc += videoTexture.eval(sp).rgb;
                }
                return half4(acc / 7.0, falloff);
            }

            float2 q;
            if (growPx <= 0.0) {
                q = offsetPx / halfPx;
            } else {
                // Continuous level instead of Kroos' ceil(): discrete levels show up as a staircase
                // in narrow glow areas. +0.5 keeps his average sampling depth (half a step inside).
                float level = growPx / stepPx + 0.5;
                q = offsetPx / (halfPx + level * stepPx);
            }
            float2 samplePx = clamp(mix(minPx, maxPx, clamp(q, -1.0, 1.0) * 0.5 + 0.5), loPx, hiPx);
            return half4(videoTexture.eval(samplePx).rgb, falloff);
        }

        half4 main(float2 fragCoord) {
            if (uSpreadLimit <= 0.0) return half4(0.0);

            float2 playerMinPx = uVideoRect.xy * uResolution;
            float2 playerSizePx = max((uVideoRect.zw - uVideoRect.xy) * uResolution, float2(1.0));
            float2 playerHalfPx = playerSizePx * 0.5;
            float2 playerCenterPx = playerMinPx + playerHalfPx;
            float2 relPx = fragCoord - playerCenterPx;

            // Early exit 1: directional masking (Wessel Kroos directions filter), relative to the player
            if ((relPx.y < -playerHalfPx.y && uDirections.x < 0.5) ||
                (relPx.x > playerHalfPx.x && uDirections.y < 0.5) ||
                (relPx.y > playerHalfPx.y && uDirections.z < 0.5) ||
                (relPx.x < -playerHalfPx.x && uDirections.w < 0.5)) {
                return half4(0.0);
            }

            // Step size and reach stay relative to the full player's major axis (keeps 16:9 identical and fixes 9:16)
            float playerMajorHalfPx = max(playerHalfPx.x, playerHalfPx.y);
            float stepPx = max(uEdgeSize * playerMajorHalfPx, 1.0);
            float maxDistPx = max(uSpreadLimit * 2.2 * playerMajorHalfPx, 1.0);

            // Early exit 2: fragment lies beyond maxDistPx from the uncropped player bounds
            float2 edgePx = abs(relPx) - playerHalfPx;
            float2 outerDist = max(edgePx, float2(0.0));
            if (dot(outerDist, outerDist) >= maxDistPx * maxDistPx) {
                return half4(0.0);
            }

            half4 projected;
            if (uFullCrop > 0.5) {
                // Player view itself is clipped to the active content rect: project 360° from the
                // full 2D cropped rect so corners radiate light instead of sampling black bars.
                projected = project(fragCoord, playerMinPx, playerSizePx,
                    uCropOffset, uCropScale, stepPx, maxDistPx);
            } else {
                // Blend across the player's diagonals (Kroos' direction triangles) to avoid a seam in the corners.
                // Outside the narrow diagonal band, only one axis projection is needed (cuts texture evals in half).
                float blendPx = max(stepPx * 0.25, 1.0);
                float verticalWeight = smoothstep(-blendPx, blendPx, edgePx.y - edgePx.x);

                if (verticalWeight <= 0.0) {
                    projected = project(fragCoord, playerMinPx, playerSizePx,
                        float2(uCropOffset.x, 0.0), float2(uCropScale.x, 1.0), stepPx, maxDistPx);
                } else if (verticalWeight >= 1.0) {
                    projected = project(fragCoord, playerMinPx, playerSizePx,
                        float2(0.0, uCropOffset.y), float2(1.0, uCropScale.y), stepPx, maxDistPx);
                } else {
                    half4 vertical = project(fragCoord, playerMinPx, playerSizePx,
                        float2(0.0, uCropOffset.y), float2(1.0, uCropScale.y), stepPx, maxDistPx);
                    half4 horizontal = project(fragCoord, playerMinPx, playerSizePx,
                        float2(uCropOffset.x, 0.0), float2(uCropScale.x, 1.0), stepPx, maxDistPx);
                    float outA = mix(horizontal.a, vertical.a, verticalWeight);
                    if (outA <= 0.0001) {
                        projected = half4(0.0);
                    } else {
                        half3 pm = mix(horizontal.rgb * horizontal.a, vertical.rgb * vertical.a, verticalWeight);
                        projected = half4(pm / outA, outA);
                    }
                }
            }

            float falloff = projected.a;
            if (falloff <= 0.0) return half4(0.0);

            half4 color = half4(projected.rgb, 1.0);

            // Contrast adjustment (around midpoint 0.5)
            if (uContrast != 1.0) {
                color.rgb = clamp(((color.rgb - 0.5) * uContrast) + 0.5, 0.0, 1.0);
            }

            // Apply vibrance boost in HSV color space
            if (uVibrance != 0.0) {
                vec3 hsv = rgb2hsv(color.rgb);
                hsv.y = saturateValue(hsv.y, uVibrance);
                color.rgb = half3(hsv2rgb(hsv));
            }

            // OLED pure blacks suppression: use max channel (V) so saturated deep blue/red
            // stay bright while near-black grays (including SurfaceView PixelCopy shadow lift)
            // drop to pure zero. Taking min(vRaw, vColor) also keeps blacks off when uContrast < 1.0.
            if (uOledMode > 0.5) {
                float vRaw = max(projected.r, max(projected.g, projected.b));
                float vColor = max(color.r, max(color.g, color.b));
                float v = min(vRaw, vColor);
                falloff *= smoothstep(0.055, 0.11, v);
            }

            float intensity = max(falloff * uBrightness, 0.0);
            float alpha = min(intensity, 1.0);

            // Output valid premultiplied alpha (rgb <= alpha <= 1.0) for proper Skia SRC_OVER blending
            half3 premulRgb = min(color.rgb * intensity, half3(alpha));
            return half4(premulRgb, alpha);
        }
    """.trimIndent()

    val runtimeShader = RuntimeShader(shaderSource)
    override val shader: Shader get() = runtimeShader

    private var lastResWidth = Float.NaN
    private var lastResHeight = Float.NaN
    private var lastTexWidth = -1
    private var lastTexHeight = -1
    private var lastCrop: CropBounds? = null

    init {
        val dummy = createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            this[0, 0] = Color.DKGRAY
        }
        updateTexture(dummy)
        updateResolution(100f, 100f)
        updateVideoRect(0.1f, 0.1f, 0.9f, 0.5f)
        updateCrop(CropBounds())
        updateSpreadLimit(0.4f)
        updateEdgeSize(0.12f)
        updateVibrance(0.0f)
        updateBrightness(1.0f)
        updateContrast(1.0f)
        updateDirections(top = true, right = true, bottom = true, left = true)
        updateFadeParams(fadeStart = 0.15f, fadeCurve = 35f)
        updateOledMode(false)
        updateFullCrop(false)
        updateDirectionalBlur(0f)
    }

    override fun updateResolution(width: Float, height: Float) {
        if (width == lastResWidth && height == lastResHeight) return
        lastResWidth = width
        lastResHeight = height
        runtimeShader.setFloatUniform("uResolution", width, height)
    }

    override fun updateVideoRect(left: Float, top: Float, right: Float, bottom: Float) {
        runtimeShader.setFloatUniform("uVideoRect", left, top, right, bottom)
    }

    override fun updateTexture(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        if (w != lastTexWidth || h != lastTexHeight) {
            lastTexWidth = w
            lastTexHeight = h
            runtimeShader.setFloatUniform("uTextureResolution", w.toFloat(), h.toFloat())
        }
        // Fresh BitmapShader per frame forces HWUI/Skia to pick up pixels mutated via Bitmap.setPixels().
        val bitmapShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        runtimeShader.setInputShader("videoTexture", bitmapShader)
    }

    override fun updateCrop(bounds: CropBounds) {
        if (bounds == lastCrop) return
        lastCrop = bounds
        val cropOffsetX = if (bounds.left.isFinite()) bounds.left.coerceIn(0f, 1f) else 0f
        val cropOffsetY = if (bounds.top.isFinite()) bounds.top.coerceIn(0f, 1f) else 0f
        val right = if (bounds.right.isFinite()) bounds.right.coerceIn(0f, 1f) else 0f
        val bottom = if (bounds.bottom.isFinite()) bounds.bottom.coerceIn(0f, 1f) else 0f
        val cropScaleX = (1f - (cropOffsetX + right)).coerceAtLeast(0.01f)
        val cropScaleY = (1f - (cropOffsetY + bottom)).coerceAtLeast(0.01f)

        runtimeShader.setFloatUniform("uCropOffset", cropOffsetX, cropOffsetY)
        runtimeShader.setFloatUniform("uCropScale", cropScaleX, cropScaleY)
    }

    override fun updateSpreadLimit(limit: Float) {
        val safe = if (limit.isFinite()) limit.coerceAtLeast(0f) else 0f
        runtimeShader.setFloatUniform("uSpreadLimit", safe)
    }

    override fun updateEdgeSize(edgeSize: Float) {
        val safe = if (edgeSize.isFinite()) edgeSize.coerceAtLeast(0f) else 0.12f
        runtimeShader.setFloatUniform("uEdgeSize", safe)
    }

    override fun updateVibrance(vibrance: Float) {
        // saturateValue() is only defined for [-1, 1]; beyond that (or NaN) the curve divides by zero
        val safe = if (vibrance.isFinite()) vibrance.coerceIn(-1f, 1f) else 0f
        runtimeShader.setFloatUniform("uVibrance", safe)
    }

    override fun updateBrightness(brightness: Float) {
        val safe = if (brightness.isFinite()) brightness.coerceAtLeast(0f) else 1f
        runtimeShader.setFloatUniform("uBrightness", safe)
    }

    override fun updateContrast(contrast: Float) {
        val safe = if (contrast.isFinite()) contrast.coerceAtLeast(0f) else 1f
        runtimeShader.setFloatUniform("uContrast", safe)
    }

    override fun updateDirections(top: Boolean, right: Boolean, bottom: Boolean, left: Boolean) {
        runtimeShader.setFloatUniform(
            "uDirections",
            if (top) 1f else 0f,
            if (right) 1f else 0f,
            if (bottom) 1f else 0f,
            if (left) 1f else 0f
        )
    }

    override fun updateFadeParams(fadeStart: Float, fadeCurve: Float) {
        val safeStart = if (fadeStart.isFinite()) fadeStart.coerceIn(0f, 1f) else 0.15f
        val safeCurve = if (fadeCurve.isFinite()) fadeCurve.coerceAtLeast(1f) else 35f
        runtimeShader.setFloatUniform("uFadeStart", safeStart)
        runtimeShader.setFloatUniform("uFadeCurve", safeCurve)
    }

    override fun updateOledMode(enabled: Boolean) {
        runtimeShader.setFloatUniform("uOledMode", if (enabled) 1f else 0f)
    }

    override fun updateFullCrop(enabled: Boolean) {
        runtimeShader.setFloatUniform("uFullCrop", if (enabled) 1f else 0f)
    }

    override fun updateDirectionalBlur(strength: Float) {
        val safe = if (strength.isFinite()) strength.coerceAtLeast(0f) else 0f
        runtimeShader.setFloatUniform("uDirectionalBlur", safe)
    }
}
