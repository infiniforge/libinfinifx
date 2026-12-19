# libinfinifx

A standalone Android library for composable GLES 3.0 image effects, simulation fields, and texture compositing. It owns shader passes and per-node GPU state. Host apps own input textures, EGL lifecycle, media clocks, audio analysis, display layout, file formats, and UI.

## Implementation status

The repository contains a portable Kotlin API/graph validator and a GLES 3.0 Android backend. Built-ins include pass-through, output-space CRT phosphor masks, logical-resolution LCD simulation, rotozoom, kaleidoscope, procedural water refraction, node-local heat-ripple and demoscene-style cellular-fire simulations, full-width lightning-spectrum, waveform oscilloscope, audio-parametric curve, plasma, and host-text scroller generators, plus alpha/additive layer composition. Thirteen JSON examples and a runnable Android sample are included.

The latest documented library change adds a moving multiscale shimmer to heat-ripple. On 2026-12-08, fx-core compilation and GLES AAR assembly passed, and the consuming InfiniMedia APK also assembled against this revision. No unit tests or separate GLSL syntax check were run for the heat-ripple update; shader-driver behavior and visual correctness remain **unverified on device**. Stereo conversion has separate headless GPU/API evidence. Earlier build details are in [builds and testing](docs/builds-and-testing.md); current status is in the [roadmap](docs/roadmap.md).

## Standalone build

Requirements: Git, JDK 17 or 21, Gradle wrapper support, Android SDK platform 36 and build tools 35.0.0. Android library minimum API is 26. GLES 3.0 is required. The wrapper pins Gradle 9.7.1 with SHA-256; AGP is 8.9.2 and Kotlin is 2.2.20. No InfiniForge app or sibling checkout is required.

Run the portable test suite without Android SDK:

    ./gradlew :fx-core:test --max-workers=1 --console=plain

Optionally validate the built-in GLSL source with `glslangValidator` installed on PATH:

    python3 scripts/validate-shaders.py

Build the Android AAR and sample APK with SDK 36 configured through ANDROID_HOME or an untracked local.properties:

    ./build.sh --max-workers=1 --console=plain

This Termux checkout was verified with its SDK under `$HOME/android-sdk`:

    ANDROID_HOME="$HOME/android-sdk" ./build.sh --no-daemon --max-workers=1 --console=plain

If Termux's Gradle setup needs its installed aapt2, add `-Pandroid.aapt2FromMavenOverride="$(command -v aapt2)"` to the Gradle invocation. The build wrapper accepts and forwards normal Gradle options to both stages.

The AAR is under fx-gles/build/outputs/aar/; the sample APK is under sample/build/outputs/apk/debug/. Exact environment evidence is in [builds and testing](docs/builds-and-testing.md).

## Quick start

Create and use the engine on the render thread after an OpenGL ES 3 context is current. Input texture and output framebuffer remain host-owned.

    val engine = GlesFxEngine()
    val preset = BuiltinPresets.all.getValue("crt-classic")
    val frame = FxFrameInput(
        presentationTimeNanos = frameClockNanos,
        deltaTimeSeconds = frameDeltaSeconds,
        frameIndex = frameNumber,
        geometry = FxGeometry(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            destinationWidth = outputWidth,
            destinationHeight = outputHeight,
        ),
        sourceTexture = FxTexture(
            name = sourceTextureId,
            width = sourceWidth,
            height = sourceHeight,
            sampling = FxSampling.NEAREST,
        ),
    )
    val result = engine.render(preset.graph, frame, FxRenderTarget(outputFramebuffer, outputWidth, outputHeight))
    if (result is FxRenderResult.Failure) {
        Log.e("FX", result.message)
    }
    engine.close()

See [API](docs/api.md) for exact lifecycle and error behavior. The sample Activity provides preset selection, synthetic audio toggling, and a generated asymmetric quadrant/checker fixture.

## Built-in presets

- neutral-pass-through
- crt-classic
- lcd-gameboy-dmg
- water-over-image
- heat-haze
- album-art-rotozoom (legacy preset name for generic rotozoom)
- kaleidoscope
- lightning-spectrum
- lightning-bolt
- lightning-beat
- audio-oscilloscope
- audio-parametric-curve
- plasma
- text-scroller
- audio-fire-overlay

Preset JSON is versioned independently from the library package. See [preset schema and examples](docs/presets.md).

## Boundaries and limits

- No app source dependency; no audio decoding or analysis; no image/model/media codecs. Hosts select and supply source data such as image textures, text frames, and optional modulation snapshots; InfiniFX owns reusable generators, filters, and compositing.
- No global mutable effect state. Each heat/fire graph node owns its own heat field.
- GLES 3.0 only. External OES textures require a host copy adapter and currently return an explicit unsupported-target result.
- RGBA8 internal targets and a 128 MiB default pool budget; no float render-target dependency, CPU readback, Vulkan, AGSL, phosphor history, or LCD ghosting yet.
- LCD monochrome dark/light RGB endpoints provide a stylized luminance remap. They cannot recover original indexed palette IDs from RGB input.
- CRT mask families are artistic approximations, not claims about specific hardware measurements.
- Maven artifacts have not been published. Consumers should pin the library source commit and use Gradle composite substitution; see [integration](docs/integration.md).

## Documentation

Start at [docs/README.md](docs/README.md). It links architecture, API, rendering, effects, simulation, audio metadata, presets, app integration, compatibility, testing, roadmap, troubleshooting, and third-party provenance.

## Lightning generators

`generator:lightning-bolt` generates a strike between two normalized points.
Its dim stepped leader travels to the destination and a bright return stroke
traces the same channel in reverse before fading to the selected RGB afterglow.
A host can drive the strike frame by frame through the age metadata channel.
`generator:lightning-spectrum` maps normalized bands to 16 staggered strike
heights. `generator:lightning-beat` picks new endpoints on audio onsets, with
estimated beat phase as a fallback. See [the generator API](docs/api.md#lightning-generators).

## Stereoscopic images

The public `GlesStereoRenderer` converts separate eyes, parallel/cross-eye pairs,
anaglyphs and Cardboard-order images, with flat single-eye output and GPU depth-
based viewpoint interpolation. `FxStereoTiltController` maps phone tilt to the
viewpoint; hosts own sensor registration. Emulator metadata detection and safe
alternating-eye capture support the first Virtual Boy, 3DS, SMS and NES use cases.
See [stereo APIs, limits and examples](docs/stereoscopic-images.md). The sample's
Stereo button demonstrates all modes without external files.
