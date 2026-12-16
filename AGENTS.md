# AGENTS.md — AmbientLight v2.0

This file defines mandatory architectural invariants, coding rules, and verification commands for all agents and contributors working on the `v2` branch of **AmbientLight for Android**.

Read `SPEC_V2.md` before starting any implementation phase.

---

## 1. Repository & Module Boundaries (Strict Invariants)

The repository is split into two published library modules and one sample app:

- `:ambientlight-core` (`io.github.lapcevichme:ambientlight-core`, package `io.github.lapcevichme.ambientlight`)
  - **FORBIDDEN runtime dependencies:** `androidx.compose.*`, `androidx.core:core-ktx`, `com.google.android.material.*`, `kotlinx-coroutines-*`, `androidx.media3.*`.
  - Pure Android SDK + Kotlin stdlib + `androidx.annotation` (+ optional `compileOnly("androidx.compose.runtime:runtime-annotation")` solely for `@Immutable` metadata — MUST NOT appear in `releaseRuntimeClasspath`).
- `:ambientlight-compose` (`io.github.lapcevichme:ambientlight-compose`, package `io.github.lapcevichme.ambientlight.compose`)
  - Depends on `:ambientlight-core` (`api`), `androidx.compose.{ui,ui-graphics,foundation}` (`api`), and `androidx.lifecycle:lifecycle-runtime-compose` (`implementation`, for `LocalLifecycleOwner`).
  - **FORBIDDEN dependencies:** `androidx.compose.material3.*`, `androidx.compose.material:material-icons-*`, `androidx.media3.*`.
  - Backdrop rendering MUST be native Compose (`Modifier.drawBehind` + `drawIntoCanvas`), NOT `AndroidView(AmbientBackdropView)`.
- `:app` (demo / sample application)
  - Hosts `AmbientSettingsBottomSheet` (Material 3), Media3 ExoPlayer demos, and e2e/performance instrumentation tests.

Any PR or change that violates module dependency boundaries is invalid.

---

## 2. Public API & Binary Compatibility Rules

- `kotlin { explicitApi() }` is mandatory in both `:ambientlight-core` and `:ambientlight-compose`.
- **No `public data class` for extensible configuration types.** `AmbientConfig` MUST be an immutable `class` with `Builder` / Kotlin DSL, `newBuilder()` / `copy {}`, and explicit `equals`/`hashCode`/`toString`.
- Do not expose internal pipeline classes (`AmbientShader`, `LetterboxDetector`, `TemporalSmoother`, `DominantColorTracker`, `FallbackAmbientRenderer`) as `public`.
- Keep Kotlin Binary Compatibility Validator (`.api` files) in sync: run `./gradlew apiCheck` on every change; run `./gradlew apiDump` only when an intentional public API change is part of the current spec phase.
- All public float/int inputs must sanitize `NaN`, `Infinity`, and out-of-range values gracefully (never throw on bad shader uniforms or animation overshoots).

---

## 3. Threading & Performance Invariants

- **Zero CPU pixel processing on Main Thread:** `Bitmap.getPixels()`, `LetterboxDetector`, `TemporalSmoother`, `DominantColorTracker`, and `FallbackAmbientRenderer` pixel computation MUST run on the dedicated `HandlerThread` owned by `AmbientEngine`.
- **`PixelCopy` runs on the same worker `HandlerThread`:** Never bounce raw `IntArray` pixel buffers through the Main Thread just to analyze them.
- **Zero per-frame heap allocations in hot paths:** Reuse preallocated `Bitmap` (ping-pong pairs), `IntArray`, `Rect`, `RectF`, and scratch buffers.
- **RenderThread safety:** Never mutate a `Bitmap` currently referenced by `BitmapShader` / `Canvas.drawBitmap` while HWUI `RenderThread` may still read it; always use ping-pong buffers.
- **Preserve proven visual quality from `v1`:** Do not rewrite or simplify the AGSL Kroos projection math, continuous ray level, 0.5px texel inset, HSV vibrance curve, OLED `min(vRaw, vColor)` cutoff, premultiplied alpha output, or downscaled `RenderNode` blur (`0.5x`/`0.25x` with sigma scaling) unless explicitly requested in `SPEC_V2.md`.

---

## 4. Code Style & Comments

- **No trivial comments:** Do not write comments that restate the code (`// set width`, `// create bitmap`).
- **Architectural & mathematical comments:** Document non-obvious shader math, color space transforms, coordinate mappings, and threading handoffs.
- **Explicit tags for edge cases:**
  - `// HACK: <reason and context>`
  - `// WORKAROUND: <Android API / GPU driver quirk>`
  - `// NOTE: <non-obvious algorithmic invariant>`
- Follow **Karpathy engineering discipline**: prefer the simplest design that satisfies `SPEC_V2.md`, do not add speculative abstractions, and keep diffs strictly scoped to the current phase.

---

## 5. Verification Before Completion

Never claim a task or phase is complete without running fresh Gradle verification commands and confirming exit code `0`:

```bash
# 1. Unit tests across all modules
./gradlew :ambientlight-core:testDebugUnitTest :ambientlight-compose:testDebugUnitTest :app:testDebugUnitTest

# 2. Release compilation & explicitApi() check
./gradlew :ambientlight-core:compileReleaseKotlin :ambientlight-compose:compileReleaseKotlin

# 3. Binary compatibility check (once BCV plugin is configured)
./gradlew apiCheck

# 4. Dependency boundary check (fails build if forbidden deps leak into :core or :compose)
./gradlew checkDependencyBoundaries
```

---

## 6. Git & Commits

- Do not commit automatically unless explicitly instructed by the user.
- Use Conventional Commits with a single-line subject: `<type>(<scope>): <short imperative description>` (e.g. `refactor(core): extract AmbientEngine with worker HandlerThread`).
- Never push to `main` or modify `main` during `v2` development; all work happens on branch `v2`.
