# Migrating from AmbientLight v1.3.0 to v2.0.0

AmbientLight `2.0.0` is a clean architectural release that splits the library into `:ambientlight-core` and `:ambientlight-compose`, moves all CPU pixel processing off the Main Thread, replaces the Compose `AndroidView(AmbientBackdropView)` wrapper with native `Modifier.drawBehind` rendering, and publishes to Maven Central.

---

## 1. Gradle Coordinates & Repository

`v2.0.0` is published on **Maven Central** (JitPack is no longer required).

**Before (v1.3.0):**
```kotlin
implementation("com.github.lapcevichme:android-ambient-light:1.3.0")
```

**After (v2.0.0):**
```kotlin
// Jetpack Compose (includes ambientlight-core transitively, zero Material 3 dependency):
implementation("io.github.lapcevichme:ambientlight-compose:2.0.0")

// Classic Views / XML only (zero Compose, Coroutines, or Material dependencies):
implementation("io.github.lapcevichme:ambientlight-core:2.0.0")
```

---

## 2. Package Renames

| v1.3.0 | v2.0.0 |
| --- | --- |
| `com.lapcevichme.ambientlight.ambient.AmbientConfig` | `io.github.lapcevichme.ambientlight.AmbientConfig` |
| `com.lapcevichme.ambientlight.ambient.AmbientBackdropView` | `io.github.lapcevichme.ambientlight.AmbientBackdropView` |
| `com.lapcevichme.ambientlight.player.InterceptingTextureView` | `io.github.lapcevichme.ambientlight.InterceptingTextureView` |
| `com.lapcevichme.ambientlight.compose.*` | `io.github.lapcevichme.ambientlight.compose.*` |

Update XML layout tags accordingly:
- `com.lapcevichme.ambientlight.ambient.AmbientBackdropView` → `io.github.lapcevichme.ambientlight.AmbientBackdropView`
- `com.lapcevichme.ambientlight.player.InterceptingTextureView` → `io.github.lapcevichme.ambientlight.InterceptingTextureView`

---

## 3. `AmbientConfig` (Builder / DSL & `AmbientDirections`)

`AmbientConfig` is now an immutable regular `class` (not a `data class`) for binary compatibility. Direction booleans are grouped into `AmbientDirections`, and all inputs are sanitized automatically on `build()` (no separate `.normalized()` call needed).

**Before (v1.3.0):**
```kotlin
val config = AmbientConfig(
    blur = 35f,
    brightness = 0.9f,
    directionTop = true,
    directionBottom = true,
    directionLeft = false,
    directionRight = false,
).normalized()

val updated = config.copy(brightness = 1.2f)
```

**After (v2.0.0):**
```kotlin
val config = AmbientConfig {
    blur = 35f
    brightness = 0.9f
    directions = AmbientDirections.Vertical
}

val updated = config.copy { brightness = 1.2f }
```

Built-in presets are now available on `AmbientConfig`: `Default`, `Subtle`, `Cinema`, `Vivid`, and `BatterySaver`.

---

## 4. `AmbientLightState` & `rememberAmbientLightState`

`AmbientLightState` now owns the backing `AmbientEngine` directly and holds a single `config: AmbientConfig` property plus reactive `dominantColor: Color?` and `detectedCrop: AmbientCropBounds`. `rememberAmbientLightState` automatically pauses/resumes with `LocalLifecycleOwner` and releases its worker thread on disposal.

**Before (v1.3.0):**
```kotlin
val state = rememberAmbientLightState(
    initialSpreadLimit = 0.55f,
    initialIsOledMode = true,
)
state.brightness = 1.2f
```

**After (v2.0.0):**
```kotlin
val state = rememberAmbientLightState(
    initialConfig = AmbientConfig {
        spreadLimit = 0.55f
        isOledMode = true
    }
)
state.updateConfig { brightness = 1.2f }
```

---

## 5. Native Compose Modifiers & Containers

`AmbientLightContainer` no longer wraps an `AndroidView(AmbientBackdropView)` and no longer passes `backdropView` to its `content` lambda. `LocalAmbientBackdropView` is replaced by `LocalAmbientLightState`.

**Before (v1.3.0):**
```kotlin
AmbientLightContainer(state = ambientState, modifier = Modifier.fillMaxSize()) { backdropView ->
    AmbientSurfaceConnector(backdropView = backdropView, surfaceView = sv)
    // ...
}
```

**After (v2.0.0):**
```kotlin
AmbientLightContainer(state = ambientState, modifier = Modifier.fillMaxSize()) {
    AmbientSurfaceConnector(state = ambientState, surfaceView = sv)
    // ...
}
```

Or use the modifiers directly without `AmbientLightContainer`:
```kotlin
Box(modifier = Modifier.fillMaxSize().ambientBackdrop(ambientState)) {
    Box(modifier = Modifier.ambientSourceBounds(ambientState)) {
        // Video or Image content
    }
}
```

---

## 6. `AmbientBackdropView` (XML / Classic Views)

Individual mutable shader properties on `AmbientBackdropView` are consolidated into `config: AmbientConfig` / `applyConfig(...)`, and frame/position methods are renamed for consistency with `AmbientEngine`:

| v1.3.0 | v2.0.0 |
| --- | --- |
| `backdropView.blur = 40f` | `backdropView.config = backdropView.config.copy { blur = 40f }` |
| `backdropView.processFrame(bitmap)` | `backdropView.submitFrame(bitmap)` |
| `backdropView.updateVideoPosition(l, t, r, b)` | `backdropView.updateSourceBounds(l, t, r, b)` |
| `backdropView.onDominantColorListener = { ... }` | `backdropView.onDominantColorChanged = { ... }` |

---

## 7. `AmbientSettingsBottomSheet` Removed from Library

To remove Material 3 and Material Icons from the published library dependencies, `AmbientSettingsBottomSheet`, `AmbientSheetColors`, and `AmbientSheetStrings` were moved out of the library into the `:app` sample module (`app/src/main/java/com/lapcevichme/ambientlight/app/settings/`). If you used the prebuilt sheet, copy those files into your app and customize them directly.

---

## 8. New Capabilities in v2.0.0

* **Image / Album Art Backdrops**: `state.submitFrame(imageBitmap)` (Compose) and `engine.submitFrame(bitmap)` / `backdropView.submitFrame(bitmap)` (Views) safely handle `Bitmap.Config.HARDWARE` and high-resolution bitmaps.
* **Custom Frame Sources**: Implement `AmbientFrameSource` and attach via `engine.attachSource(...)` or `state.attachSource(...)`.
* **Detected Crop Exposure**: Observe `state.detectedCrop` (Compose) or `engine.onDetectedCropChanged` / `backdropView.onDetectedCropChanged` (Views).
