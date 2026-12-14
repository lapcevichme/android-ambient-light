# AmbientLight for Android

[![JitPack](https://jitpack.io/v/lapcevichme/android-ambient-light.svg)](https://jitpack.io/#lapcevichme/android-ambient-light)
[![API](https://img.shields.io/badge/API-24%2B-brightgreen.svg?style=flat)](https://android-arsenal.com/api?level=24)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0%2B-blue.svg?logo=kotlin)](https://kotlinlang.org)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![Featured in jetc.dev #336](https://img.shields.io/badge/Featured_in-jetc.dev_%23336-blue?style=flat&logo=jetpackcompose&logoColor=white)](https://jetc.dev/issues/336.html)

An ambient light glow effect library for Android video players. Powered by **AGSL Runtime Shaders** (Android 13+) and **Skia Hardware RenderEffect Blur** (Android 12+), ported from [Wessel Kroos's ambient light engine](https://github.com/WesselKroos/youtube-ambilight).

<p align="center">
  <img src="https://github.com/user-attachments/assets/dec442a7-b24a-4d95-b50c-50beb3c44bf1" width="400" alt="Ambient Light Showcase" />
  <br>
  <sub>Demo video: <a href="https://www.youtube.com/watch?v=S6_pO9xj4iM">The Larping Tombstone - "Looping the Rooms (Larping the Rooms)" (Remix)</a></sub>
</p>

## Features

* **Perimeter Ray-Casting**: Samples video borders to project ambient light and rays outward from the edges of the player.

* **Zero-Allocation Frame Buffers**: Reuses preallocated `128x72` bitmap and pixel buffers for frame capture to avoid garbage collection churn during playback.

* **Letterbox & Pillarbox Detection**: Automatically detects and crops out black bars (21:9, 4:3, etc.) in real time so the glow originates from actual video frames.

* **OLED Cutoff Mode**: Suppresses low-luminance glow on dark scenes to preserve pure black pixels.

* **Directional Masks**: Independent toggles for Top, Bottom, Left, and Right light projection.

* **HSV Vibrance & Contrast**: Non-linear saturation boosting and contrast adjustment ported from Wessel Kroos's WebGL shaders.

* **API 24+ Fallbacks**: Uses AGSL ray-casting on Android 13+, RenderEffect hardware blur on Android 12, and a hardware-filtered Canvas fallback on Android 7.0-11.

* **Compose & Views Interop**: First-class support for Jetpack Compose (`AmbientLightContainer`) and traditional XML layouts (`AmbientBackdropView`).

* **Prebuilt Settings Sheet**: Optional YouTube-styled dark bottom sheet for tweaking shader parameters at runtime.

## Installation

Add JitPack to your root `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

Add the dependency to your module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.lapcevichme:android-ambient-light:1.2.0")
}
```

## Quick Start

### 1. Jetpack Compose

Wrap your **entire screen** (or the full area where you want the glow to bleed) in `AmbientLightContainer`, and keep inner layouts transparent so the backdrop shines through beneath the player and surrounding UI:

```kotlin
@Composable
fun VideoPlayerScreen(exoPlayer: ExoPlayer, videoAspectRatio: Float = 16f / 9f) {
    val ambientState = rememberAmbientLightState()

    AmbientLightContainer(
        state = ambientState,
        onDominantColorChanged = { color -> /* optional: tint chrome or system bars */ },
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AmbientVideoSurface(
                onAttach = { exoPlayer.setVideoTextureView(it) },
                onDetach = { exoPlayer.clearVideoTextureView(it) },
                attachKey = exoPlayer,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(videoAspectRatio)
            )

            // Keep surrounding UI backgrounds transparent so the glow bleeds behind them
            VideoDetailsContent(modifier = Modifier.fillMaxWidth())
        }
    }
}
```

> **Tip:** Avoid wrapping only the video player in a tightly sized `AmbientLightContainer` (e.g. `height(240.dp)`), or the glow will be hard-clipped at the container bounds. Also drive `videoAspectRatio` from `Player.Listener.onVideoSizeChanged` (or use Media3 `PlayerView`) so portrait/ultrawide videos are not stretched.
>
> Use `AmbientSurfaceView` instead of `AmbientVideoSurface` for lower-power `SurfaceView` (`PixelCopy`) playback.

### 2. Using with Media3 `PlayerView`

Standard Media3 `PlayerView` creates a plain `SurfaceView` (default) or `TextureView` internally — not `InterceptingTextureView`. To integrate `AmbientLight` with `PlayerView` (keeping built-in controls, subtitles, and `resize_mode`), use its default `SurfaceView` and attach `playerView.videoSurfaceView as? SurfaceView`:

**Compose:**
```kotlin
AmbientLightContainer(
    state = ambientState,
    modifier = Modifier.fillMaxSize().background(Color.Black)
) { backdropView ->
    var surfaceView by remember { mutableStateOf<SurfaceView?>(null) }

    surfaceView?.let { sv ->
        AmbientSurfaceConnector(backdropView = backdropView, surfaceView = sv)
    }

    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                player = exoPlayer
                surfaceView = videoSurfaceView as? SurfaceView
            }
        },
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    )
}
```

**XML / Views:**
```kotlin
(playerView.videoSurfaceView as? SurfaceView)?.let { surfaceView ->
    ambientBackdrop.attachSurfaceView(surfaceView)
}

// In onDestroyView() / onDestroy():
ambientBackdrop.detachSurfaceView()
```

### 3. Shared Surface (Portrait ↔ Fullscreen)

When sharing a single `InterceptingTextureView` across layouts (e.g. portrait ↔ fullscreen) without recreating the video decoder, hoist the view and link it with `AmbientVideoConnector` (or `AmbientSurfaceConnector` for `SurfaceView`):

```kotlin
val context = LocalContext.current
val sharedTextureView = remember(context) { InterceptingTextureView(context) }

DisposableEffect(exoPlayer, sharedTextureView) {
    exoPlayer.setVideoTextureView(sharedTextureView)
    onDispose { exoPlayer.clearVideoTextureView(sharedTextureView) }
}

AmbientLightContainer(state = ambientState, modifier = Modifier.fillMaxSize()) { backdropView ->
    AmbientVideoConnector(backdropView = backdropView, textureView = sharedTextureView)

    AndroidView(
        factory = {
            (sharedTextureView.parent as? ViewGroup)?.removeView(sharedTextureView)
            sharedTextureView
        },
        modifier = if (isFullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    )
}
```

### 4. Classic Android Views / XML

```xml
<FrameLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="320dp">

    <!-- Layer 0: Ambient light backdrop beneath the player -->
    <com.lapcevichme.ambientlight.ambient.AmbientBackdropView
        android:id="@+id/ambientBackdrop"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        app:ambientBlur="30"
        app:ambientBrightness="1.0"
        app:ambientSpreadLimit="0.40"
        app:ambientDetectLetterbox="true" />

    <!-- Layer 1: Foreground video player with explicit bounds so ambient glow is visible around it -->
    <com.lapcevichme.ambientlight.player.InterceptingTextureView
        android:id="@+id/videoTexture"
        android:layout_width="match_parent"
        android:layout_height="200dp"
        android:layout_gravity="center"
        android:layout_marginStart="16dp"
        android:layout_marginEnd="16dp" />
</FrameLayout>
```

In your Activity / Fragment:

```kotlin
// Automatically links frame extraction and synchronizes layout, scroll, and animation coordinates
ambientBackdrop.attachTextureView(videoTexture)

// Attach to ExoPlayer
exoPlayer.setVideoTextureView(videoTexture)

// In onDestroyView() / onDestroy():
ambientBackdrop.detachTextureView()
exoPlayer.clearVideoTextureView(videoTexture)
```


## AmbientLightState & Custom Controls

`AmbientLightContainer` is driven by `AmbientLightState`, an observable state holder backed by Compose snapshot state. Updating any property immediately updates the shader uniforms on the next frame.

You can build your own configuration UI by binding controls directly to `state`:

```kotlin
@Composable
fun CustomAmbientControls(state: AmbientLightState) {
    Column(modifier = Modifier.padding(16.dp)) {
        Switch(
            checked = state.isEnabled,
            onCheckedChange = { state.isEnabled = it }
        )
        Slider(
            value = state.brightness,
            onValueChange = { state.brightness = it },
            valueRange = 0f..2f
        )
        Slider(
            value = state.blur,
            onValueChange = { state.blur = it },
            valueRange = 0f..100f
        )
        Button(onClick = { state.resetToDefaults() }) {
            Text("Reset to defaults")
        }
    }
}
```

### State Properties Reference

| Property | Type | Default | Description |
| ----- | ----- | ----- | ----- |
| `state.isEnabled` | `Boolean` | `true` | Master toggle to enable or disable ambient lighting |
| `state.brightness` | `Float` | `1.0f` | Light brightness multiplier (`0.0f` .. `2.0f`) |
| `state.blur` | `Float` | `30f` | Blur strength as in youtube-ambilight: sigma = 0.25% of the player height per unit (`0f` .. `100f`) |
| `state.vibrance` | `Float` | `0.0f` | HSV saturation boost curve (`-1.0f` .. `1.0f`) |
| `state.contrast` | `Float` | `1.0f` | Ray contrast factor (`0.5f` .. `1.5f`) |
| `state.spreadLimit` | `Float` | `0.40f` | Ray reach from video edges, relative to video width (`0.0f` .. `2.5f`) |
| `state.edgeSize` | `Float` | `0.12f` | How deep inside the frame border colors are sampled; Kroos' edge size (`0.0f` .. `0.5f`) |
| `state.fadeStart` | `Float` | `0.15f` | Distance along the spread where edge falloff begins (`0.0f` .. `0.40f`) |
| `state.fadeCurve` | `Float` | `35f` | Steepness of the spread falloff curve (`10f` .. `70f`) |
| `state.flickerReduction` | `Int` | `10` | Temporal smoothing percentage (`0` .. `100`) |
| `state.isOledMode` | `Boolean` | `false` | Deep black cutoff to eliminate weak glow on OLED panels |
| `state.directionalBlur` | `Boolean` | `false` | Anisotropic blur along ray direction to keep bright rays crisp against dark areas |
| `state.detectLetterbox` | `Boolean` | `true` | Real-time detection of horizontal black bars (top & bottom, e.g. 21:9) |
| `state.detectPillarbox` | `Boolean` | `false` | Real-time detection of vertical black sidebars (left & right, e.g. 4:3) |
| `state.cropLetterbox` | `Boolean` | `false` | Clips detected black bars on the player view (`View.setClipBounds`) so glow fills the bar area. Requires a transparent background behind the video view, may clip hardcoded subtitles inside black bars, and requires API 29+ on `SurfaceView` |
| `state.directionTop` | `Boolean` | `true` | Independent toggle for top glow |
| `state.directionBottom` | `Boolean` | `true` | Independent toggle for bottom glow |
| `state.directionLeft` | `Boolean` | `true` | Independent toggle for left glow |
| `state.directionRight` | `Boolean` | `true` | Independent toggle for right glow |
| `state.maxFps` | `Int` | `30` | Maximum ambient capture rate in FPS (`<= 0` = unlimited for `TextureView`, fallback `30` for `SurfaceView`) |
| `state.resetToDefaults()` | Method | - | Resets all parameters to default values |

### Dominant Color Callback

To react to the current dominant video color (for example, tinting chrome, controls, or system bars):
* **Compose:** pass `onDominantColorChanged = { color: Color -> ... }` to `AmbientLightContainer`.
* **Views:** assign `ambientBackdrop.onDominantColorListener = { argb: Int -> ... }`.

## Settings Bottom Sheet

If you want a ready-made configuration UI, you can display the built-in bottom sheet:

```kotlin
var showSettings by remember { mutableStateOf(false) }

if (showSettings) {
    AmbientSettingsBottomSheet(
        state = ambientState,
        onDismissRequest = { showSettings = false }
    )
}
```

An explicit `AmbientConfig` overload (and embeddable `AmbientSettingsContent`) is also available if you are managing parameters in a `ViewModel` / `StateFlow`.

### Customizing Theme & Colors (Material 3 / Material You)

By default, the settings sheet uses a dark monochromatic palette (`AmbientSheetColors.Default`). You can override individual tokens or map them to your app's `MaterialTheme.colorScheme`:

```kotlin
val materialColors = AmbientSheetColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor = MaterialTheme.colorScheme.onSurface,
    secondaryContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor = MaterialTheme.colorScheme.primary,
    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    cardBackgroundColor = MaterialTheme.colorScheme.surfaceContainer,
    cardBorderColor = MaterialTheme.colorScheme.outlineVariant,
    switchCheckedTrackColor = MaterialTheme.colorScheme.primary,
    switchCheckedThumbColor = MaterialTheme.colorScheme.onPrimary,
    statusActiveColor = MaterialTheme.colorScheme.primary // or default pastel green Color(0xFF81C784)
)

AmbientSettingsBottomSheet(
    state = ambientState,
    onDismissRequest = { showSettings = false },
    colors = materialColors
)
```

### Customizing Labels & Localization

The sheet bundles English and Russian resources (`res/values/strings.xml`, `res/values-ru/strings.xml`). You can override any subset of labels in code via `AmbientSheetStrings.default(...)` — or override all of them for other languages:

```kotlin
val customStrings = AmbientSheetStrings.default(
    title = "Glow Settings",
    subtitle = "My Video Player"
)

AmbientSettingsBottomSheet(
    state = ambientState,
    onDismissRequest = { showSettings = false },
    strings = customStrings
)
```

You can also localize by providing your own `res/values-<locale>/strings.xml` overriding the `ambient_*` string keys.

## Architecture & Limitations

### `TextureView` vs `SurfaceView`

AmbientLight supports both rendering surfaces:

| Aspect | `InterceptingTextureView` (`attachTextureView`) | `SurfaceView` (`attachSurfaceView` via `PixelCopy`) |
| --- | --- | --- |
| **Visual sync on scroll/animations** | Frame-accurate (same View layer) | Slight (~1 frame) lag/desync during fast scrolling or animations |
| **Battery / Power** | Higher (composited through GPU) | **Lower** (video renders through hardware overlay) |
| **UI thread cost** | ~3–4 ms synchronous `getBitmap()` readback | Minimal (`PixelCopy` runs asynchronously on a background `HandlerThread`) |
| **Media3 `PlayerView` compatibility** | Not directly compatible (`PlayerView` creates a plain `TextureView`, not `InterceptingTextureView`) | **Works out of the box** via `playerView.videoSurfaceView as? SurfaceView` |
| **DRM / Widevine L1** | Not supported | **Still not supported** (OS blocks reading `FLAG_SECURE` surfaces) |

**Compose (`SurfaceView`):**
```kotlin
AmbientLightContainer(state = ambientState, modifier = Modifier.fillMaxWidth().height(320.dp)) {
    AmbientSurfaceView(
        onAttach = { exoPlayer.setVideoSurfaceView(it) },
        onDetach = { exoPlayer.clearVideoSurfaceView(it) },
        attachKey = exoPlayer,
        modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f / 9f)
    )
}
```

**XML / Views (`SurfaceView`):**
```kotlin
ambientBackdrop.attachSurfaceView(videoSurfaceView)
// In onDestroyView() / onDestroy():
ambientBackdrop.detachSurfaceView()
```

* **Zero-Allocation Capture**: Both modes reuse preallocated `128x72` buffers and respect `maxFps` (default `30`; for `SurfaceView`, `maxFps <= 0` falls back to `30` fps).

* **Scrollable Feeds (`LazyColumn` / `RecyclerView`)**: Avoid placing an `AmbientBackdropView` inside every list item. Instead, host a single `AmbientLightContainer` / `AmbientBackdropView` behind the entire list and attach only the currently playing video view — coordinate tracking follows scrolling automatically.

* **DRM / Protected Content**: Secure video playback (Widevine L1) requires a protected hardware surface (`FLAG_SECURE`), which blocks CPU/GPU pixel readback at the OS level for **both** `TextureView` and `SurfaceView` (`PixelCopy`). Protected streams silently back off and leave the ambient glow off.

## Credits & Acknowledgements

* **Ambient Light Engine**: Ported from [youtube-ambilight](https://github.com/WesselKroos/youtube-ambilight) by Wessel Kroos.
* **Demo Video Footage**: [The Larping Tombstone - "Looping the Rooms (Larping the Rooms)" (Remix)](https://www.youtube.com/watch?v=S6_pO9xj4iM).

## License

MIT License. See [LICENSE](LICENSE) for details.
