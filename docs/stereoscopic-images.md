# Stereoscopic images and emulator frames

`GlesStereoRenderer` accepts decoded GLES 2D textures and converts between separate
left/right images, parallel and cross-eye double-wide images, anaglyph images,
Cardboard-order output and flat single-eye output. `VIEWPOINT` uses GPU stereo
correspondence to synthesize an intermediate viewpoint. `FxStereoTiltController`
converts host-supplied accelerometer/gravity samples into that viewpoint position.

Hosts retain image decoding, file selection through libinfiniselect, sensor
subscription/lifecycle, emulator execution, frame clocks and the destination
framebuffer. This library adds no storage picker, codec, emulator dependency,
Cardboard SDK dependency, Activity or EGL-context owner. The sample demonstrates
all inputs and outputs using generated fixtures and optional phone tilt.

## Input and output contracts

| Input API | Interpretation |
| --- | --- |
| `FxStereoInput.Separate(left, right)` | Two textures, or two cropped regions of one texture; matching oriented/cropped aspect ratio required. Different resolutions are resampled to the left eye's size. |
| `FxStereoInput.SideBySide(image, PARALLEL)` | Left eye on the left, right eye on the right; also plain Cardboard-order pairs. |
| `FxStereoInput.SideBySide(image, CROSS_EYE)` | Right eye on the left, left eye on the right. |
| `FxStereoInput.Anaglyph(image, glasses)` | Approximate grayscale eyes recovered from the specified channel masks. |
| `GlesStereoFramePairer.capture(...)` | Copies and pairs adjacent explicitly tagged alternating-eye frames, before a core overwrites its video texture. |

Crop/orientation is applied before unpacking a double-wide input. Its resulting
width must be even. Linear sampling is clamped within each eye so the packed seam
cannot bleed into the other eye. Crops use normalized bottom-left GL coordinates.
Region hints use coordinates in the original texture. All eye inputs are
normalized to private RGBA8 sRGB/premultiplied textures.

`FxStereoMode.entries` provides the output choices: `FLAT_LEFT`, `FLAT_RIGHT`,
`ANAGLYPH`, `PARALLEL`, `CROSS_EYE`, `CARDBOARD`, `VIEWPOINT`. `renderEyes` writes
to two distinct caller-owned targets. Conversion preserves eye order explicitly;
flat output selects one eye and removes stereoscopic parallax. Packed outputs
contain two full-aspect views, with centered letterboxing as needed inside each
half. Pixels outside the caller's target viewport are preserved.

Supported anaglyph masks are red/cyan, red/blue, red/green, green/magenta and
amber/blue. Encoding selects channels from each eye in linear premultiplied
color. Decoding estimates each eye's luminance from its surviving channels and
returns grayscale. Missing colors, hidden surfaces, clipping and previously
applied color-correction matrices cannot be recovered. Anaglyph input returns a
`lossy-anaglyph-input` diagnostic. Prefer native eye textures or lossless packed
pairs when available, especially for emulator pipelines.

## Using the converter and ordinary effect graphs

Create and call the renderer on one GL thread with its GLES3 context current:

```kotlin
val stereo = GlesStereoRenderer()
val input = FxStereoInput.Separate(leftTexture, rightTexture, contentVersion = videoFrame)
val result = stereo.render(input, target,
    FxStereoOptions(mode = FxStereoMode.CROSS_EYE))

// Convert any supported input back to separate targets.
val eyes = stereo.renderEyes(input, leftTarget, rightTarget)

// Produce a single flat image.
stereo.render(input, target, FxStereoOptions(FxStereoMode.FLAT_LEFT))
```

The target can be an app-owned texture/FBO which then becomes the ordinary
`FxFrameInput.sourceTexture` for `GlesFxEngine`. Stereo conversion is a separate
input/output operation; existing effect graphs, their discovery lists and preset
schema v1 keep their existing contracts. No synthetic second graph source is
introduced. Hosts can apply effects to each eye separately before packing.

## GPU and accelerometer-driven viewpoint

`VIEWPOINT` estimates bidirectional horizontal disparities from a rectified
(left/right horizontally aligned) pair. A bounded five-tap matcher searches both
positive and negative disparities. Defaults: a maximum 256-pixel estimation
dimension and a ±16-estimation-pixel search; caps are 512 and ±32. The cached map
stores signed disparities and matching confidence in RGBA8. Iterative backward
warping aligns the two views for blending; weak or missing matches fall back to
the nearer original eye. Positions 0 and 1 reproduce the respective original eye.

This provides limited horizontal parallax between the original viewpoints. It
does not reconstruct a complete scene, fill hidden surfaces, correct arbitrary
unrectified pairs or provide six-degree-of-freedom navigation. Moving sprites,
shutter frames separated in time, flat areas and occlusions can produce matching
artifacts. No frame-time or perceptual quality guarantee is claimed.

```kotlin
// Host sensor thread: choose TYPE_GRAVITY, or TYPE_ACCELEROMETER as a fallback.
val tilt = FxStereoTiltController(maxTiltDegrees = 15f)
val position = tilt.updateAcceleration(x, y, z, sensorTimestampNanos, displayRotationDegrees)
// Publish the immutable float to the GL thread.
stereo.render(input, target, FxStereoOptions(FxStereoMode.VIEWPOINT, viewPosition = position))
```

The controller uses elapsed-time gravity filtering, auto-centers the first valid
sample and display-rotation changes, ignores invalid/stale samples and clamps the
viewpoint to [0,1]. `recenter()` selects the current tilt as neutral; `reset()`
starts a new sensor session. Hosts register/unregister sensors with their own
lifecycle. The accelerometer includes gravity; it supplies tilt, not absolute
camera position. See [Android motion sensors](https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion).

## Cardboard-order and lens-warped images

`CARDBOARD` uses left/right parallel ordering and an optional per-eye
`FxStereoLensProfile`. Defaults are an identity map: a plain parallel pair.
Each lens defines a normalized center, scale and nonnegative radial coefficients
`k1`, `k2`; the sampling map is `center + delta * scale * (1 + k1*r² + k2*r⁴)`.
Already warped packed input can specify the same profile in `SideBySide`; the
normalizer applies its bounded inverse before conversion. Previous edge clipping
remains lost.

This is a configurable radial image mapping. Real Cardboard viewers need their
own optical calibration, projection and eye parameters, as described by the
[Cardboard lens-distortion API](https://developers.google.com/cardboard/reference/c/group/lens-distortion).
The library does not parse viewer QR codes, guess calibration or import the SDK's
mesh/projection model. A host using that SDK may instead render separate eye
targets and pass them to its calibrated distortion renderer.

## Detecting emulator source modes

`FxStereoDetector.detect(FxStereoHints(...))` consumes authoritative core/video
metadata. Explicit packing overrides take priority, followed by stereo-disabled,
native eye surfaces/regions, known core options and shutter-eye signals. The
result includes packing, glasses mask, status and a reason; `bind` constructs
an input only when enough information is available. Unknown results retain the
ordinary presentation or request a host/user selection. No pixel/color/aspect
heuristic silently reclassifies games.

| First consumers | Recognized contract / required host information |
| --- | --- |
| Virtual Boy | `vb_3dmode` and `vb_anaglyph_preset`; known anaglyph masks or parallel output. Nonzero side-by-side separation requires explicit eye crops. Unsupported line-interleaved/Cyberscope outputs remain explicit. |
| Nintendo 3DS | Native top-screen eye textures/regions, or recognized `citra_render_3d` options. A combined frame needs the stereo top-screen crop or both eye regions. The lower touchscreen and a top/bottom display layout are never assumed to be left/right eyes. |
| Sega Master System 3D | An explicit emulated glasses/shutter eye signal selects frame-sequential input. Console identity alone cannot identify an active 3D game or shutter phase. |
| NES/Famicom 3D | Explicit shutter signals for shutter-based output; explicit anaglyph packing/mask for games producing anaglyph video. NES identity alone does not imply either mode. |

The known option mappings are based on the upstream
[Beetle VB definitions](https://github.com/libretro/beetle-vb-libretro/blob/master/libretro_core_options.h)
and [3DS core stereo options](https://github.com/azahar-emu/azahar/blob/master/src/citra_libretro/core_settings.cpp).
Options must describe the actual rendered output. A selected core setting cannot
recover an eye already discarded by that core. Recommended host configuration is
native eyes or gap-free side-by-side output before any anaglyph/color filtering.

```kotlin
val detected = FxStereoDetector.detect(FxStereoHints(
    platform = FxStereoPlatform.VIRTUAL_BOY,
    coreOptions = currentCoreOptions,
))
val input = detected.bind(frameTexture, contentVersion = videoFrame)
// Null means missing/unsupported layout, missing eye regions, or sequential capture required.
```

For a reusable core video texture, capture on the GL thread before its next upload:

```kotlin
when (val captured = framePairer.capture(emulationFrame, shutterEye, frameTexture, duplicateFrame)) {
    is GlesStereoCapture.Ready -> stereo.render(captured.input, target, selectedOptions)
    is GlesStereoCapture.Pending -> keepOrDrawOrdinaryFrame()
    is GlesStereoCapture.Failure -> showRenderError(captured.message)
}
```

Frames must have monotonic emulation-frame numbers and explicit left/right tags.
Only adjacent genuinely new opposite-eye frames form a pair. Dropped, repeated,
stale, same-eye or untagged frames cannot swap eye assignment. `reset()` is required
on content changes, seeks, resets and video-format/phase discontinuities. Capture
copies both eyes, so an emulator may reuse its original input texture. A Ready
pair's textures belong to the pairer and remain valid only until its next
capture/reset/close; render them immediately. The portable `FxStereoFramePairer<T>`
is also available for hosts that already own stable frame snapshots.

The InfiniPlay integration is a separate app milestone. This change does not edit
or patch emulator implementations. Hosts must expose actual eye surfaces, video
regions and shutter signals through their own public integration layer.

## Resources, failure and lifecycle

Each renderer/pairer has its own bounded 128 MiB default texture pool, including
cached eye textures and disparity maps; minimum configurable budget is 4 MiB.
No CPU image readback occurs in rendering. The optional test scripts read pixels
for assertions. Target dimensions are bounded by the GPU's queried maximum.
External OES inputs are rejected. Supply the correct target `attachedTextureName`
for feedback-loop detection, and never write into an input texture.

Normalized eyes are cached by input texture metadata and `contentVersion`.
Increment that version for every changed image/video pair, including reuse of the
same GL names; alternatively call `invalidate()`. Disparity is recalculated only
when the input or depth options change. Flat/format conversions do not compute a
disparity map. Cache sizes are visible through `diagnostics()`.

Source textures and output FBOs remain host-owned; normal rendering does not delete
them. Sampler filters are temporarily changed and restored. Passes preserve the
caller's read/draw FBOs, viewport, program, scissor, enables, color mask, clear color,
active texture unit and 2D bindings on units 0–2. Separate-eye writes are not
transactional: a later failure may leave an earlier output updated.

Use the creating thread and current context for render/capture/invalidate/reset
and close. Errors return typed results; constructor/metadata validation and thread
or context misuse throw. After context loss call `abandonAfterContextLoss()` on
the owning thread and create new objects for the new context. It abandons dead
names without deleting them in another context. Normal `close()` deletes only
library-owned resources while their original context is current.
