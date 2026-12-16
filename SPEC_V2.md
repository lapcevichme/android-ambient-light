# AmbientLight v2.0.0 — Architecture & Specification

Status: **Draft / Target Spec for branch `v2`**  
Target Maven Central coordinates:
- `io.github.lapcevichme:ambientlight-core:2.0.0`
- `io.github.lapcevichme:ambientlight-compose:2.0.0`

---

## 1. Goals & Non-Goals

### Goals
1. **Clean multi-module split**:
   - `:ambientlight-core` — pure Android library (`minSdk 24`, `compileSdk 35`, `Java 11`, Kotlin `2.0` API level), zero Compose / Material 3 / Coroutines / Media3 dependencies.
   - `:ambientlight-compose` — native Jetpack Compose integration with zero Material 3 / Icons dependencies and zero `AndroidView` wrapper for the ambient backdrop.
   - `:app` — demo app (`minSdk 24`, aligned with the library) hosting `AmbientSettingsBottomSheet` (moved out of library), Media3 examples, and e2e/benchmark tests.
2. **Off-main-thread CPU pipeline**: move `getPixels()`, `LetterboxDetector`, `TemporalSmoother`, `DominantColorTracker`, and CPU fallback projection off the Main Thread onto a dedicated `HandlerThread`.
3. **Unified `AmbientRenderer` & `AmbientEngine`**: decouple rendering and frame processing from `android.view.View` so both XML (`AmbientBackdropView`) and Compose (`Modifier.ambientBackdrop`) share one renderer.
4. **Extensible `AmbientFrameSource` abstraction**: first-class support for `SurfaceView` (`PixelCopy`), `InterceptingTextureView`, and `Bitmap` / Compose `ImageBitmap` (for album art, image cards, custom players).
5. **ABI-safe, ergonomic Public API**: immutable `class AmbientConfig` (not `data class`) with `Builder`, Kotlin DSL, presets, and `detectedCrop` exposure.
6. **Maven Central readiness**: `com.vanniktech.maven.publish` (Central Portal) + Kotlin `binary-compatibility-validator`.

### Non-Goals (explicitly out of scope for `2.0.0`)
- No dedicated `:ambientlight-media3` module (provide a concise 5-line integration snippet in `README.md`; reconsider for `2.1.0`).
- No OpenGL ES / Vulkan `OES_EGL_image_external` zero-copy video surface pipeline (keep the proven `PixelCopy` / `TextureView` / AGSL + `RenderNode` architecture).
- No DRM / Widevine L1 (`FLAG_SECURE`) bypass (blocked by Android OS).
- No `v1` binary/source compatibility shims (clean `2.0.0` breaking change with `MIGRATION_V2.md`).

---

## 2. Module Graph & Packages

```
:ambientlight-core
  namespace: io.github.lapcevichme.ambientlight.core
  package:   io.github.lapcevichme.ambientlight
  deps:      androidx.annotation
             compileOnly(androidx.compose.runtime:runtime-annotation) // @Immutable metadata only, 0 runtime deps

:ambientlight-compose
  namespace: io.github.lapcevichme.ambientlight.compose
  package:   io.github.lapcevichme.ambientlight.compose
  deps:      api(project(":ambientlight-core"))
             api(androidx.compose.ui)
             api(androidx.compose.ui-graphics)
             api(androidx.compose.foundation)
             implementation(androidx.lifecycle:lifecycle-runtime-compose) // LocalLifecycleOwner

:app
  deps:      implementation(project(":ambientlight-compose"))
             Media3, Material 3, AmbientSettingsBottomSheet (moved from v1 library)
```

---

## 3. Public API Specification

### 3.1 `:ambientlight-core` (`package io.github.lapcevichme.ambientlight`)

#### `AmbientCropBounds`
Immutable value type representing normalized `[0f..1f]` detected black bar insets:
```kotlin
public class AmbientCropBounds(
    public val top: Float = 0f,
    public val bottom: Float = 0f,
    public val left: Float = 0f,
    public val right: Float = 0f,
) {
    public val isEmpty: Boolean
    // equals, hashCode, toString
    public companion object {
        public val None: AmbientCropBounds
    }
}
```

#### `AmbientDirections`
Immutable directional mask:
```kotlin
public class AmbientDirections(
    public val top: Boolean = true,
    public val right: Boolean = true,
    public val bottom: Boolean = true,
    public val left: Boolean = true,
) {
    // equals, hashCode, toString
    public companion object {
        public val All: AmbientDirections
        public val Vertical: AmbientDirections   // top + bottom
        public val Horizontal: AmbientDirections // left + right
    }
}
```

#### `AmbientConfig`
Immutable `class` (NOT `data class`) implementing `Parcelable` **manually** (no `kotlin-parcelize` plugin), with `Builder`, Kotlin DSL, and presets. All default values and clamp/sanitization ranges from `v1` (`AmbientConfig.normalized()`) are preserved unchanged to keep existing unit tests and visual behavior consistent:
```kotlin
public class AmbientConfig private constructor(
    public val isEnabled: Boolean,
    public val blur: Float,
    public val brightness: Float,
    public val vibrance: Float,
    public val contrast: Float,
    public val spreadLimit: Float,
    public val edgeSize: Float,
    public val fadeStart: Float,
    public val fadeCurve: Float,
    public val flickerReduction: Int,
    public val isOledMode: Boolean,
    public val directionalBlur: Boolean,
    public val detectLetterbox: Boolean,
    public val detectPillarbox: Boolean,
    public val cropLetterbox: Boolean,
    public val directions: AmbientDirections,
    public val maxFps: Int,
) : Parcelable {
    public fun newBuilder(): Builder
    public fun copy(block: Builder.() -> Unit): AmbientConfig

    public class Builder {
        public var isEnabled: Boolean
        public var blur: Float
        public var brightness: Float
        public var vibrance: Float
        public var contrast: Float
        public var spreadLimit: Float
        public var edgeSize: Float
        public var fadeStart: Float
        public var fadeCurve: Float
        public var flickerReduction: Int
        public var isOledMode: Boolean
        public var directionalBlur: Boolean
        public var detectLetterbox: Boolean
        public var detectPillarbox: Boolean
        public var cropLetterbox: Boolean
        public var directions: AmbientDirections
        public var maxFps: Int
        public fun build(): AmbientConfig // normalizes & clamps all values
    }

    public companion object {
        public const val MAX_FPS_LIMIT: Int = 120
        public val Default: AmbientConfig
        public val Subtle: AmbientConfig
        public val Cinema: AmbientConfig
        public val Vivid: AmbientConfig
        public val BatterySaver: AmbientConfig
    }
}

public inline fun AmbientConfig(block: AmbientConfig.Builder.() -> Unit): AmbientConfig
```

#### `AmbientFrameSource` & Built-in Sources
```kotlin
public interface AmbientFrameSource {
    public fun attach(sink: AmbientFrameSink)
    public fun detach()
    public fun setPaused(paused: Boolean) {}
    public fun onCropChanged(crop: AmbientCropBounds, applyViewClip: Boolean) {}
}

public interface AmbientFrameSink {
    public val workerHandler: Handler
    public val config: AmbientConfig
    public fun isBarDetectionSettled(): Boolean
    public fun submitPixelsFromWorker(pixels: IntArray, width: Int, height: Int, timestampMs: Long)
    public fun submitBitmap(bitmap: Bitmap)
    public fun updateSourceBounds(left: Float, top: Float, right: Float, bottom: Float)
}
```

Built-in factory helpers / classes in `:ambientlight-core`:
- `SurfaceViewFrameSource(surfaceView, backdropOriginProvider = null, trackBounds = true, downsampleWidth = 128, downsampleHeight = 72)` — runs `PixelCopy` directly on `sink.workerHandler` with idle backoff, `SurfaceHolder.Callback`, and optional opt-in `clipBounds`.
  - When `trackBounds = true`, maps `surfaceView` bounds relative to `backdropOriginProvider` (in XML: `AmbientBackdropView` window origin + scale; in Compose `AmbientSurfaceConnector`: `Modifier.ambientBackdrop`'s recorded window origin).
  - When `trackBounds = false` (used by `AmbientSurfaceView` where Compose `Modifier.ambientSourceBounds` owns bounds), skips `OnPreDrawListener` traversal so it never overwrites Compose-reported bounds.
- `TextureViewFrameSource(textureView: InterceptingTextureView, backdropOriginProvider = null, trackBounds = true, downsampleWidth = 128, downsampleHeight = 72)` — captures `getBitmap()` into ping-pong buffer on UI and dispatches pixel extraction & analysis to `sink.workerHandler` (same `backdropOriginProvider` / `trackBounds` contract).
- `InterceptingTextureView` — kept in `io.github.lapcevichme.ambientlight` for scroll/animation frame-accurate `TextureView` use cases.

#### `AmbientEngine`
Core lifecycle + worker pipeline + renderer coordinator (no dependency on being a `View`):
```kotlin
public class AmbientEngine(
    initialConfig: AmbientConfig = AmbientConfig.Default,
) {
    public var config: AmbientConfig
    public val framesProcessed: Long
    public val detectedCrop: AmbientCropBounds
    public val dominantColor: Int?

    // All three callbacks are guaranteed to be invoked on the Main Thread
    public var onFrameReady: (() -> Unit)?
    public var onDominantColorChanged: ((Int) -> Unit)?
    public var onDetectedCropChanged: ((AmbientCropBounds) -> Unit)?

    public fun attachSource(source: AmbientFrameSource)
    public fun detachSource(source: AmbientFrameSource? = null)
    public fun submitFrame(bitmap: Bitmap)
    public fun updateSourceBounds(left: Float, top: Float, right: Float, bottom: Float)
    public fun setPaused(paused: Boolean)
    public fun reset()
    public fun draw(canvas: Canvas, width: Int, height: Int)
    public fun release()
}
```
- **`submitFrame(bitmap: Bitmap)` contract:** safely handles `Bitmap.Config.HARDWARE` (API 26+: copies to software `ARGB_8888`, downscales into a preallocated `128×72` software buffer, and recycles the temporary copy) and arbitrary high-resolution bitmaps (4K covers) on the caller side before handing off to `workerHandler`. Never retains a reference to the caller's `Bitmap` (safe if caller recycles it).
- **Callback threading guarantee:** `onFrameReady`, `onDominantColorChanged`, and `onDetectedCropChanged` are always dispatched on the Main Thread (`Looper.getMainLooper()`).

#### `AmbientBackdropView` (XML / Classic Views)
Thin `android.view.View` wrapper around `AmbientEngine`:
- Parses XML attributes (`attrs.xml`) into `AmbientConfig`.
- Delegates `onDraw(canvas)` → `engine.draw(canvas, width, height)`.
- Delegates `onSaveInstanceState` / `onRestoreInstanceState` via `AmbientConfig` `Parcelable`.
- Convenience methods: `attachSurfaceView(...)`, `detachSurfaceView(...)`, `attachTextureView(...)`, `detachTextureView(...)`, `submitFrame(Bitmap)`, `reset()`, `applyConfig(AmbientConfig)`.
- Manages pause/resume automatically on `onAttachedToWindow` / `onDetachedFromWindow` / `onVisibilityChanged` / `onWindowVisibilityChanged`.

---

### 3.2 `:ambientlight-compose` (`package io.github.lapcevichme.ambientlight.compose`)

#### `AmbientLightState`
Single Compose state holder owning an `AmbientEngine` (kept `internal` so external callers cannot overwrite `engine.onFrameReady` / `engine.config` and break Compose snapshot synchronization):
```kotlin
@Stable
public class AmbientLightState(
    initialConfig: AmbientConfig = AmbientConfig.Default,
) {
    public var config: AmbientConfig // backed by mutableStateOf; syncs to engine.config
    public val dominantColor: Color? // backed by mutableStateOf
    public val detectedCrop: AmbientCropBounds // backed by mutableStateOf
    internal val engine: AmbientEngine

    public fun updateConfig(block: AmbientConfig.Builder.() -> Unit)
    public fun resetToDefaults()
    public fun attachSource(source: AmbientFrameSource)
    public fun detachSource(source: AmbientFrameSource? = null)
    public fun setPaused(paused: Boolean)
    public fun submitFrame(bitmap: ImageBitmap)
    public fun submitFrame(bitmap: Bitmap)
    public fun reset()
}

@Composable
public fun rememberAmbientLightState(
    initialConfig: AmbientConfig = AmbientConfig.Default,
): AmbientLightState
```
- `rememberAmbientLightState` persists **only `AmbientConfig`** via `rememberSaveable` (which is `Parcelable`) and constructs `AmbientLightState` with regular `remember`, so navigation backstack transitions never resurrect a released instance.
- Subscribes to `androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle` (`ON_START` → `setPaused(false)`, `ON_STOP` → `setPaused(true)`) so `PixelCopy` and worker processing pause automatically when the Activity/screen goes to background.
- Calls `engine.release()` via `DisposableEffect` on disposal to cleanly shut down the worker `HandlerThread`.
- `AmbientEngine` starts its worker `HandlerThread` lazily (`ensureWorkerThread()`) and can safely restart it if a caller reuses an `AmbientEngine` / `AmbientLightState` after `release()`.

#### Native Compose Modifiers & Containers
- `Modifier.ambientBackdrop(state: AmbientLightState): Modifier`
  - Reads an internal frame-tick `IntState` bumped by `engine.onFrameReady` inside `drawBehind` (re-draws without recomposing the subtree!).
  - Calls `drawIntoCanvas { state.engine.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt()) }`.
  - Records container window position via `onGloballyPositioned` for relative source bounds mapping.
- `Modifier.ambientSourceBounds(state: AmbientLightState): Modifier`
  - Uses Compose `onGloballyPositioned` to report the video/image slot bounds relative to the backdrop container — zero `ViewTreeObserver.OnPreDrawListener` traversal needed in pure Compose layouts.
- `AmbientLightContainer(state, modifier, onDominantColorChanged, content)`
  - Convenience `Box` applying `Modifier.ambientBackdrop(state)` and providing `LocalAmbientLightState`.
  - Observes `state.dominantColor` via `LaunchedEffect(state.dominantColor)` to invoke `onDominantColorChanged` — never overwrites `engine.onDominantColorChanged` directly.
- `AmbientSurfaceView(...)` & `AmbientVideoSurface(...)`
  - High-level Composables attaching `SurfaceViewFrameSource` / `TextureViewFrameSource` to `LocalAmbientLightState.current` and applying `Modifier.ambientSourceBounds(state)`.
- `AmbientSurfaceConnector(state, surfaceView, ...)` & `AmbientVideoConnector(state, textureView, ...)`
  - Low-level connectors for external views (e.g., Media3 `PlayerView.videoSurfaceView as? SurfaceView` or shared portrait↔fullscreen surfaces).

---

## 4. Threading & Memory Model

```
[SurfaceView] ──PixelCopy──▶ [Worker HandlerThread]
[TextureView] ──getBitmap(pingPong)──▶ [Worker HandlerThread]
[Bitmap]      ──copy/read──▶ [Worker HandlerThread]
                                      │
                                      ▼
                     getPixels() → LetterboxDetector
                                 → TemporalSmoother (writes next ping-pong Bitmap)
                                 → DominantColorTracker
                                 → FallbackAmbientRenderer (if API < 33)
                                      │
                         AtomicReference<RenderSnapshot>
                                      │
                                      ▼
                         Main Thread: onFrameReady()
                         (View.postInvalidateOnAnimation() or Compose frameTick++)
                                      │
                                      ▼
                         draw(canvas, w, h):
                           - API 33+: AGSL RuntimeShader + downscaled RenderNode blur
                           - API 31-32: FallbackAmbientRenderer + downscaled RenderNode blur
                           - API 24-30: FallbackAmbientRenderer (Canvas)
```

Key guarantees:
1. Worker thread owns all mutable state of `LetterboxDetector`, `TemporalSmoother`, and `DominantColorTracker` — no locks inside hot pixel loops.
2. Config updates are passed as immutable `AmbientConfig` references (`@Volatile`).
3. Ping-pong `Bitmap` pair ensures HWUI `RenderThread` never reads a `Bitmap` while the worker thread calls `setPixels()`.
4. **Paused / static frame re-projection on API < 33:** `AmbientEngine` retains the latest downscaled frame pixels, `sourceBounds`, and `viewportSize` on the worker thread. Whenever `config`, `sourceBounds`, or `viewportSize` changes while paused (or on a static `Bitmap` cover), the engine schedules a coalesced re-projection on `workerHandler` so `FallbackAmbientRenderer` updates immediately.
5. **Software `Canvas` safety:** `AmbientRenderer.draw()` always checks `canvas.isHardwareAccelerated` before using `RenderNode` or AGSL `RuntimeShader`, falling back cleanly to `FallbackAmbientRenderer` on software canvases (Compose Preview, screenshot tests, software layers).
6. `AmbientEngine.release()` stops the `HandlerThread` (`quitSafely()`), detaches sources, and clears all bitmap/pixel buffers.

---

## 5. Preserved Core Algorithms (from v1)

Port the following battle-tested implementations from `v1` into `:ambientlight-core` (`internal`) with all existing JVM unit tests intact:
- `AmbientShader.kt` (AGSL shader + uniform caching)
- `LetterboxDetector.kt` (1256-line Kroos bar detector + adaptive throttling + smooth reframing)
- `TemporalSmoother.kt` (LUT cubic blend + scene cut bypass + FPS-independent scaling)
- `DominantColorTracker.kt` (drift threshold + FPS-independent smoothing)
- `FallbackAmbientRenderer.kt` (CPU projection + box blur + `ColorMatrix`)
- Downscaled `RenderNode` blur (`0.5x` / `0.25x` with inverted sigma math) inside `AmbientRenderer.kt`.

---

## 6. Build, Quality & Maven Central Publishing

- **Publishing plugin:** `com.vanniktech.maven.publish` (`0.37.0`) configured in both `:ambientlight-core` and `:ambientlight-compose` targeting Sonatype Central Portal (manual release, GPG signing via Gradle properties/CI secrets, sources + javadoc jars, MIT license, SCM metadata). Uses `JavadocJar.Empty()` during development; replace with Dokka (`JavadocJar.Dokka(...)`) in Phase 6 for full KDoc JARs before publishing `2.0.0`.
- **Binary Compatibility Validator:** `org.jetbrains.kotlinx.binary-compatibility-validator` (`0.18.1`) wired directly to AGP 9.x `bundleLibCompileToJarRelease` via `KotlinApiBuildTask` / `KotlinApiCompareTask` for `:ambientlight-core` and `:ambientlight-compose` (`:app` ignored). AGP-generated `R` (`R`, `R$attr`, `R$styleable`) and `BuildConfig` classes are excluded via `ignoredClasses` so resource IDs do not churn `.api` files. Run `apiDump` at the end of each phase that introduces public API so `apiCheck` stays green continuously.
- **Dependency Boundary Gate:** `checkDependencyBoundaries` inspects `releaseRuntimeClasspath` of `:ambientlight-core` and `:ambientlight-compose` and is wired into each module's `check` lifecycle task alongside `apiCheck`.
- **Explicit API:** `kotlin { explicitApi() }` in both library modules.

---

## 7. Phased Implementation Plan

Execute phases sequentially. Every phase must pass all verification commands from `AGENTS.md` before moving to the next.

1. **Phase 1 — Gradle Multi-Module Skeleton & Tooling**
   - Create `:ambientlight-core` and `:ambientlight-compose` in `settings.gradle.kts` (temporarily keeping `:app` compiling).
   - Configure `com.vanniktech.maven.publish`, `binary-compatibility-validator` (or Kotlin `abiValidation`), and a `checkDependencyBoundaries` Gradle verification task that fails the build if forbidden dependencies appear in `:ambientlight-core` or `:ambientlight-compose` `releaseRuntimeClasspath`.
   - Verify `./gradlew checkDependencyBoundaries` passes cleanly.
2. **Phase 2 — Core Config, Algorithms & Renderer (`:ambientlight-core`)**
   - Implement `AmbientConfig`, `AmbientCropBounds`, `AmbientDirections`.
   - Migrate `AmbientShader`, `LetterboxDetector`, `TemporalSmoother`, `DominantColorTracker`, `FallbackAmbientRenderer` + unit tests to `io.github.lapcevichme.ambientlight`.
   - Extract `AmbientRenderer` (AGSL + downscaled `RenderNode` blur + fallback).
3. **Phase 3 — `AmbientEngine`, Worker Thread & `AmbientFrameSource` (`:ambientlight-core`)**
   - Implement `AmbientEngine` with `HandlerThread` pipeline and atomic snapshot publication.
   - Implement `SurfaceViewFrameSource`, `TextureViewFrameSource`, `InterceptingTextureView`, and thin `AmbientBackdropView`.
   - Add unit tests for threading handoff, `AmbientConfig` normalization/Parcelable, and source lifecycle.
4. **Phase 4 — Native Compose Layer (`:ambientlight-compose`)**
   - Implement `AmbientLightState`, `rememberAmbientLightState`, `Modifier.ambientBackdrop`, `Modifier.ambientSourceBounds`, `AmbientLightContainer`, `AmbientSurfaceView`, `AmbientVideoSurface`, and connectors.
   - Add `ImageBitmap` support for static/dynamic image backdrops.
5. **Phase 5 — Sample App Migration & Cleanup**
   - Move `AmbientSettingsBottomSheet`, `AmbientSettingsComponents`, `AmbientSettingsSections`, `AmbientSheetStrings`, and settings string resources (`values/strings.xml`, `values-ru/strings.xml`) into `:app`.
   - Move `AmbientBackdropViewRenderTest.kt` (and `AmbientTestHostActivity.kt`) from `:ambientlight/src/androidTest/` into `:ambientlight-core/src/androidTest/`, and add `AmbientConfigParcelableTest.kt` testing `writeToParcel` / `CREATOR.createFromParcel` on a real `android.os.Parcel`.
   - Lower `:app` `minSdk` from `28` to `24` (matching the library) and guard/fix any API 25–28 calls in `:app` so the demo builds and runs cleanly on API 24+.
   - Migrate `:app` scenes and instrumentation/e2e tests to `v2` API; remove old `:ambientlight` module.
   - Finalize `.api` dumps (`./gradlew apiDump`) and run full verification (`test`, `compileReleaseKotlin`, `apiCheck`).
6. **Phase 6 — Documentation & Release Prep**
   - Configure Dokka in `:ambientlight-core` and `:ambientlight-compose` and switch `AndroidSingleVariantLibrary` from `JavadocJar.Empty()` to Dokka-generated KDoc JARs for Maven Central.
   - Update `README.md` for `2.0.0` (Maven Central coords, Compose `Modifier` + Media3 5-line snippet + Image backdrop example).
   - Write `MIGRATION_V2.md` (`v1.3.0` → `v2.0.0`).
