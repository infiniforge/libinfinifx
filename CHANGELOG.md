# Changelog

## 0.1.1 — Unreleased

- Make water crests less regular with smooth, moving value-noise domain warping and an adjustable irregularity control.
- Add moving, aspect-correct multiscale shimmer noise to heat-ripple refraction and use the simulated heat field to strengthen distortion near its lower plume.
- Replace the source-raster CRT treatment with resolution-independent output-space aperture-grille, shadow-mask, and slot-mask shaders.
- Replace the source-resolution LCD palette remap with a configurable logical pixel grid, 1/2/4/8-bit grayscale or color quantization, grayscale tint, and RGB/BGR vertical/horizontal subpixels.
- Anti-alias LCD pixel and subpixel separators with output-footprint coverage; add a configurable light panel-tint or dark separator tone.
- Anti-alias CRT phosphor triads, shadow-mask dots, and slot-mask edges using output-fragment coverage.
- Arrange dot-type shadow masks as staggered triangular RGB phosphors with dark matrix gaps, driving each dot from its matching input channel.
- Render slot masks as rounded vertical RGB phosphors with staggered gaps and a stable RGB column order.
- Keep rotozoom and the display filters generic in the shared library; update built-in presets and contracts for CRT v2 and LCD v3 display descriptors.

- Add source fallback for unconnected built-in filter inputs and blend bases; explicit links continue to select the previous chain output.
- Add full-width `generator:lightning-spectrum` with an original animated lightning shader, normalized 16-band input, an idle preview, and an alpha-compositable preset.
- Add generic `generator:oscilloscope`, `generator:parametric-curve`, and `generator:plasma` visuals; carry bounded signed waveform samples through audio frame metadata.
- Replace the static fire field update with a demoscene-style cellular heat propagation pass, randomized source row, maximum-default lateral turbulence, and a warm transparent palette; live RMS, peak, bands and onsets lift rise independently from brightness and fuel gain.

- Add registry-backed `BuiltinFx.availableFilters` and `availableGenerators` lists.
- Add host-supplied `FxTextInput` and `generator:text-scroller` with configurable font family, angle, size, scroll speed, and timed title overlays.
- Add the text-scroller preset and document host data selection versus library processing ownership.
- Add animated `distort:rotozoom` with optional normalized RMS/low-band and onset-event response.
- Add configurable `distort:kaleidoscope`.
- Add `album-art-rotozoom` and `kaleidoscope` preset graphs.
- Preserve source aspect/crop/orientation across multi-pass graph stages with one destination-sized normalization pass.
- Normalize graph source geometry once so multi-pass chains preserve source aspect ratio.
- Document the Infinimedia host adapter and its temporary random-stage policy.


## 0.1.0 — 2026-11-20

- Added portable effect descriptors, frame/audio metadata, graph validation, fixed-step planning, and built-in preset models.
- Added GLES 3.0 graph executor, RGBA8 target pool, shader cache, state restoration, and original CRT/LCD/water/heat/fire/composition shaders.
- Added schema-v1 JSON preset codec, six preset examples, and a standalone Android sample.
- Added a repeatable glslangValidator helper for built-in shader source syntax checks.
- Six portable JVM tests and Android preset-codec tests pass; Android AAR/sample build passes with SDK 36 configured; all nine shader stages pass glslang syntax validation.
- Real-device shader/runtime, visual correctness, and performance acceptance remain unverified.

## Unreleased — stereo image pipeline

- Add separate-eye, side-by-side/cross-eye, anaglyph and configurable Cardboard
  conversion with flattened single-eye output.
- Add bounded GPU disparity estimation, intermediate-view synthesis and a portable
  accelerometer/gravity tilt controller.
- Add metadata-based emulator mode detection, 3DS eye-region handling and safe
  alternating-eye GPU capture for shutter-based sources.
- Add a standalone stereo sample, portable tests and real GLES pixel/API probes.
