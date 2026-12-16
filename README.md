# AmbientLight for Android

[![Maven Central](https://img.shields.io/maven-central/v/io.github.lapcevichme/ambientlight-core.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.lapcevichme/ambientlight-core)
[![API](https://img.shields.io/badge/API-24%2B-brightgreen.svg?style=flat)](https://android-arsenal.com/api?level=24)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0%2B-blue.svg?logo=kotlin)](https://kotlinlang.org)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![Featured in jetc.dev #336](https://img.shields.io/badge/Featured_in-jetc.dev_%23336-blue?style=flat&logo=jetpackcompose&logoColor=white)](https://jetc.dev/issues/336.html)

A real-time YouTube-style ambient light engine for Android video players and image backdrops. Powered by **AGSL Runtime Shaders** (Android 13+), **downscaled `RenderNode` hardware blur** (Android 12+), and an **off-main-thread CPU pipeline** (Android 7.0+), ported from [Wessel Kroos's ambient light engine](https://github.com/WesselKroos/youtube-ambilight).

> Upgrading from `v1.x`? See [MIGRATION_V2.md](MIGRATION_V2.md).

<p align="center">
  <img src="https://github.com/user-attachments/assets/dec442a7-b24a-4d95-b50c-50beb3c44bf1" width="400" alt="Ambient Light Showcase" />
  <br>
  <sub>Demo video: <a href="https://www.youtube.com/watch?v=S6_pO9xj4iM">The Larping Tombstone - "Looping the Rooms (Larping the Rooms)" (Remix)</a></sub>
</p>

## Modules

AmbientLight `2.0.0` is split into two focused artifacts with strict dependency boundaries:

| Artifact | Coordinates | Dependencies |
| --- | --- | --- |
| **Core** (Engine, `AmbientBackdropView`, `SurfaceView`/`TextureView`/`Bitmap` sources) | `io.github.lapcevichme:ambientlight-core:2.0.0` | Pure Android SDK + Kotlin stdlib + `androidx.annotation` (zero Compose, Material, Coroutines, or Media3) |
| **Compose** (Native `Modifier.ambientBackdrop`, `AmbientLightState`, containers & surfaces) | `io.github.lapcevichme:ambientlight-compose:2.0.0` | `:ambientlight-core` + Compose UI/Foundation + `lifecycle-runtime-compose` (zero Material 3 or Media3) |

## Features

* **Off-Main-Thread Pipeline**: All CPU pixel work (`getPixels()`, `LetterboxDetector`, `TemporalSmoother`, `DominantColorTracker`, and CPU fallback projection) runs on a dedicated worker `HandlerThread` with ping-pong `Bitmap` buffers.
* **Native Jetpack Compose Rendering**: `Modifier.ambientBackdrop(state)` draws directly via `drawBehind` + `drawIntoCanvas` with draw-phase-only invalidation — zero `AndroidView` backdrop wrapper and zero subtree recomposition per video frame.
* **Perimeter Ray-Casting & Downscaled Blur**: Samples video/image borders using Wessel Kroos's stacked projector math, continuous ray levels, 0.5px texel inset, and `0.5x`/`0.25x` `RenderNode` blur.
* **Letterbox & Pillarbox Detection**: Real-time black bar detection (21:9, 4:3, etc.) with optional `cropLetterbox` view clipping and exposed `detectedCrop`.
* **Video & Image Support**: First-class `SurfaceView` (`PixelCopy`), `InterceptingTextureView`, `Bitmap`, Compose `ImageBitmap` (album art, image cards), and custom `AmbientFrameSource` implementations.
* **ABI-Safe Configuration**: Immutable `AmbientConfig` with `Builder`, Kotlin DSL, `Parcelable`, and built-in presets (`Default`, `Subtle`, `Cinema`, `Vivid`, `BatterySaver`).
* **API 24+ Fallbacks**: AGSL + `RenderNode` blur on Android 13+, CPU projection + `RenderNode` blur on Android 12, and CPU projection + box blur on Android 7.0–11 and software canvases (Compose Preview).

## Installation

Both artifacts are published on **Maven Central**:

```kotlin
dependencies {
    // For Jetpack Compose apps (transitively exposes ambientlight-core):
    implementation("io.github.lapcevichme:ambientlight-compose:2.0.0")

    // Or for Views / XML-only apps (zero Compose dependencies):
    implementation("io.github.lapcevichme:ambientlight-core:2.0.0")
}
```

## Quick Start

### 1. Jetpack Compose (`Modifier.ambientBackdrop`)

Apply `Modifier.ambientBackdrop(state)` to the full screen (or glow region) and `Modifier.ambientSourceBounds(state)` to the video/image slot, keeping surrounding UI backgrounds transparent so the glow bleeds behind them:

```kotlin
import io.github.lapcevichme.ambientlight.AmbientConfig
import io.github.lapcevichme.ambientlight.compose.AmbientLightContainer
import io.github.lapcevichme.ambientlight.compose.AmbientSurfaceView
import io.github.lapcevichme.ambientlight.compose.rememberAmbientLightState

@Composable
fun VideoPlayerScreen(exoPlayer: ExoPlayer, videoAspectRatio: Float = 16f / 9f) {
    val ambientState = rememberAmbientLightState(AmbientConfig.Cinema)

    AmbientLightContainer(
        state = ambientState,
        onDominantColorChanged = { color -> /* optional: tint chrome or system bars */ },
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AmbientSurfaceView(
                onAttach = { exoPlayer.setVideoSurfaceView(it) },
                onDetach = { exoPlayer.clearVideoSurfaceView(it) },
                attachKey = exoPlayer,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(videoAspectRatio),
            )
            VideoDetailsContent(modifier = Modifier.fillMaxWidth())
        }
    }
}
```

> Use `AmbientVideoSurface` instead of `AmbientSurfaceView` if you need frame-accurate sync during rapid scrolling or animations (`InterceptingTextureView`).

### 2. Media3 `PlayerView` (5-Line Integration)

Attach `PlayerView`'s built-in `SurfaceView` via `AmbientSurfaceConnector` — zero Media3 dependency required in the library:

```kotlin
val ambientState = rememberAmbientLightState()
var surfaceView by remember { mutableStateOf<SurfaceView?>(null) }

surfaceView?.let { AmbientSurfaceConnector(state = ambientState, surfaceView = it) }

Box(modifier = Modifier.fillMaxSize().background(Color.Black).ambientBackdrop(ambientState)) {
    AndroidView(
        factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer; surfaceView = videoSurfaceView as? SurfaceView } },
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
    )
}
```

### 3. Static / Dynamic Image Backdrops (`ImageBitmap` / Album Art)

Submit any `ImageBitmap` or Android `Bitmap` (including `Bitmap.Config.HARDWARE` and 4K covers — safely downscaled off the caller reference):

```kotlin
@Composable
fun AlbumArtCard(cover: ImageBitmap) {
    val ambientState = rememberAmbientLightState(AmbientConfig.Vivid)

    LaunchedEffect(cover) {
        ambientState.submitFrame(cover)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .ambientBackdrop(ambientState),
    ) {
        Image(
            bitmap = cover,
            contentDescription = null,
            modifier = Modifier
                .size(260.dp)
                .ambientSourceBounds(ambientState)
                .clip(RoundedCornerShape(16.dp)),
        )
    }
}
```

### 4. Classic Android Views / XML (`ambientlight-core`)

```xml
<FrameLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="320dp">

    <io.github.lapcevichme.ambientlight.AmbientBackdropView
        android:id="@+id/ambientBackdrop"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        app:ambientBlur="30"
        app:ambientBrightness="1.0"
        app:ambientSpreadLimit="0.40"
        app:ambientDetectLetterbox="true" />

    <io.github.lapcevichme.ambientlight.InterceptingTextureView
        android:id="@+id/videoTexture"
        android:layout_width="match_parent"
        android:layout_height="200dp"
        android:layout_gravity="center"
        android:layout_marginHorizontal="16dp" />
</FrameLayout>
```

```kotlin
ambientBackdrop.attachTextureView(videoTexture)
exoPlayer.setVideoTextureView(videoTexture)

// Or with Media3 PlayerView's SurfaceView:
(playerView.videoSurfaceView as? SurfaceView)?.let { ambientBackdrop.attachSurfaceView(it) }

// In onDestroyView() / onDestroy():
ambientBackdrop.detachTextureView()
exoPlayer.clearVideoTextureView(videoTexture)
```

## Configuration & Presets

Build immutable `AmbientConfig` instances using the Kotlin DSL, `Builder`, or presets:

```kotlin
val config = AmbientConfig {
    blur = 35f
    brightness = 0.95f
    vibrance = 0.25f
    spreadLimit = 0.55f
    isOledMode = true
    directions = AmbientDirections.Vertical
    maxFps = 30
}

// Mutate Compose state:
ambientState.updateConfig {
    brightness = 1.2f
    isOledMode = true
}

// Or apply a built-in preset:
ambientState.config = AmbientConfig.Cinema // Default, Subtle, Cinema, Vivid, BatterySaver
```

### Configuration Properties

| Property | Type | Default | Description |
| --- | --- | --- | --- |
| `isEnabled` | `Boolean` | `true` | Master toggle to enable or disable ambient lighting |
| `blur` | `Float` | `30f` | Blur strength: sigma = 0.25% of player height per unit (`0f`..`100f`) |
| `brightness` | `Float` | `1.0f` | Linear brightness multiplier (`0.0f`+) |
| `vibrance` | `Float` | `0.0f` | HSV saturation response curve (`-1.0f`..`1.0f`) |
| `contrast` | `Float` | `1.0f` | Ray contrast factor around 0.5 midpoint (`0.0f`+) |
| `spreadLimit` | `Float` | `0.40f` | Ray reach from video edges, relative to player major axis (`0.0f`+) |
| `edgeSize` | `Float` | `0.12f` | Kroos sampling depth step size (`0.0f`+) |
| `fadeStart` | `Float` | `0.15f` | Normalized spread distance where falloff begins (`0.0f`..`1.0f`) |
| `fadeCurve` | `Float` | `35f` | Steepness of spread falloff curve (`1.0f`+) |
| `flickerReduction` | `Int` | `10` | Temporal smoothing percentage (`0`..`100`) |
| `isOledMode` | `Boolean` | `false` | Per-pixel deep-black cutoff preserving pure black on OLED panels |
| `directionalBlur` | `Boolean` | `false` | Anisotropic blur along ray depth |
| `detectLetterbox` | `Boolean` | `true` | Real-time horizontal black bar detection (e.g. 21:9) |
| `detectPillarbox` | `Boolean` | `false` | Real-time vertical black sidebar detection (e.g. 4:3) |
| `cropLetterbox` | `Boolean` | `false` | Clips detected bars via `View.clipBounds` so glow fills bar area (API 29+ on `SurfaceView`) |
| `directions` | `AmbientDirections` | `AmbientDirections.All` | Directional mask (`All`, `Vertical`, `Horizontal`, or custom `top`/`right`/`bottom`/`left`) |
| `maxFps` | `Int` | `30` | Maximum capture rate (`0` = unlimited for `TextureView`, fallback `30` for `SurfaceView`; capped at `120`) |

> **Settings UI:** To keep `:ambientlight-compose` free of Material 3 dependencies, the reference `AmbientSettingsBottomSheet` lives in the `:app` sample module (`app/src/main/java/com/lapcevichme/ambientlight/app/settings/`). Copy or adapt it to your design system.

## Architecture & Limitations

### `TextureView` vs `SurfaceView`

| Aspect | `InterceptingTextureView` | `SurfaceView` (`PixelCopy`) |
| --- | --- | --- |
| **Visual sync on scroll/animations** | Frame-accurate (same View layer) | Slight (~1 frame) lag during fast scrolling/animations |
| **Battery / Power** | Higher (composited through GPU) | **Lower** (hardware overlay) |
| **UI thread cost** | Lightweight `getBitmap()` into ping-pong buffer (`getPixels()` runs on worker thread) | Minimal (`PixelCopy` + `getPixels()` both run on worker thread) |
| **Media3 `PlayerView` compatibility** | Requires custom `InterceptingTextureView` | **Works out of the box** via `playerView.videoSurfaceView as? SurfaceView` |
| **DRM / Widevine L1** | Not supported (`FLAG_SECURE`) | Not supported (`FLAG_SECURE`) |

* **Scrollable Feeds (`LazyColumn` / `RecyclerView`)**: Host a single `Modifier.ambientBackdrop(state)` / `AmbientBackdropView` behind the list and attach only the currently playing item.
* **DRM / Protected Content**: Widevine L1 (`FLAG_SECURE`) blocks pixel readback at the OS level for both `TextureView` and `SurfaceView`; protected streams back off silently.

## Credits & Acknowledgements

* **Ambient Light Engine**: Ported from [youtube-ambilight](https://github.com/WesselKroos/youtube-ambilight) by Wessel Kroos.
* **Demo Video Footage**: [The Larping Tombstone - "Looping the Rooms (Larping the Rooms)" (Remix)](https://www.youtube.com/watch?v=S6_pO9xj4iM).

## License

MIT License. See [LICENSE](LICENSE) for details.
