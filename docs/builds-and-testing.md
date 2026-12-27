# Builds and testing

## Toolchain and commands

Pinned build tools: Gradle 9.7.1 wrapper (SHA-256 checked), Kotlin 2.2.20, Android Gradle Plugin 8.9.2, compile SDK 36, min SDK 26. JVM bytecode target is 17. Android modules need platform 36/build tools 35.0.0. No sibling checkout or source dependency is needed.

Portable headless tests:

    ./gradlew :fx-core:test --max-workers=1 --console=plain

Optional GLSL source syntax check (requires `glslangValidator` on PATH):

    python3 scripts/validate-shaders.py

Android library plus sample:

    ./gradlew :fx-gles:assembleDebug :sample:assembleDebug --max-workers=1 --console=plain

Combined helper:

    ./build.sh --max-workers=1 --console=plain

Termux command verified in this checkout (SDK at `$HOME/android-sdk`; the option is passed because the already-running Gradle daemon did not inherit the exported SDK path):

    ANDROID_HOME="$HOME/android-sdk" ./build.sh --no-daemon --max-workers=1 --console=plain

For Termux with its installed aapt2, if needed, add `-Pandroid.aapt2FromMavenOverride="$(command -v aapt2)"` to the Gradle invocation.

## Recorded results

Environment: Termux on Android, Linux aarch64, OpenJDK 21.0.13.1, Gradle 9.7.1 wrapper, date 2026-11-20. Android SDK 36 and build tools 35.0.0 were installed under `$HOME/android-sdk`; ANDROID_HOME was initially unset.

- PASS: `./gradlew :fx-core:test --max-workers=1 --console=plain` — 6 portable JVM tests passed, targeting JVM 17.
- PASS: `ANDROID_HOME="$HOME/android-sdk" ./build.sh --no-daemon --max-workers=1 --console=plain` — JVM tests, `:fx-gles:assembleDebug`, and `:sample:assembleDebug` completed. The AAR and debug APK were produced.
- PASS: `python3 scripts/validate-shaders.py` with glslangValidator on PATH; the vertex shader plus all eight fragment shader variants passed (9 shader stages). This is a source syntax check, not a GLES device-driver compile/link test.
- Android build emitted an SDK XML version 4 compatibility warning from the installed SDK tools, an experimental Termux aapt2 override warning, and Gradle deprecation notices. The build completed successfully despite them.
- The first Android compile exposed mismatched Java/Kotlin targets and a Kotlin cross-module smart-cast error. Both were fixed; the final combined command passed.
- `adb devices -l` reported no connected device. No shader-driver compilation, screenshot comparison, surface/context recreation, GPU timing, memory stress, FPS, thermal, or sample runtime test was run. Visual correctness and performance are **not verified on device**.
- PASS: GitHub Actions run [44845197052](https://github.com/infiniforge/libinfinifx/actions/runs/44845197052) for commit `c092d64` completed successfully on an SDK-equipped hosted runner. It ran the combined test/AAR/APK build; it does not perform GPU visual acceptance. The runner added non-failing maintenance annotations for pinned Actions v4/Node runtime versions.

## Unreleased effect and geometry update (2026-11-20)

- PASS: `./gradlew :fx-core:test --max-workers=1 --console=plain` — 7 portable tests passed, including the new rotozoom/kaleidoscope registry and preset validation.
- PASS: `python3 scripts/validate-shaders.py` — 11 GLES shader stages passed glslang syntax validation, including rotozoom and kaleidoscope.
- PASS: `ANDROID_HOME="$HOME/android-sdk" ./build.sh --no-daemon --max-workers=1 --console=plain` — portable tests, fx-gles Android unit-test task, AAR assembly, and sample APK assembly completed.
- A first `./build.sh` without Android SDK environment failed during `:fx-gles:testDebugUnitTest` dependency setup because SDK location was not set. The documented retry with `ANDROID_HOME` passed.
- The Infinimedia adapter and its host-side unit tests have not yet been built in this checkout. No GLES driver, Android device, screenshot, or performance run was performed. The source changes are not visually verified on device.

## Text-scroller and registry addition (2026-11-20)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew :fx-core:compileKotlin :fx-gles:assembleDebug :sample:assembleDebug --no-daemon --max-workers=1 --console=plain -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` — fx-core compilation, GLES AAR assembly, and sample APK assembly completed.
- The build emitted the installed SDK XML v4 compatibility warning, the experimental Termux aapt2 override warning, and Gradle deprecation notices. No test task or standalone GLSL syntax checker was run for this addition. No GLES device visual check was run.

## Lightning-spectrum generator addition (2026-11-20)

- PASS: `./gradlew :fx-core:test --max-workers=1 --console=plain` — 8 portable JVM tests passed.
- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./build.sh --no-daemon --max-workers=1 --console=plain` — 3 GLES preset-codec tests passed; the `fx-gles` AAR and sample APK assembled.
- PASS: `python3 scripts/validate-shaders.py` — all 12 stages passed glslang syntax checks, including `LIGHTNING_SPECTRUM`.
- Infinimedia graph wiring/editor changes and these library changes have not yet received an Android build in the consuming repository at the time of this record.
- `adb devices -l` reports no connected device. GLES driver compilation, actual lightning appearance, surface composition, and device performance remain unverified.

## CRT/LCD filter update (2026-12-07)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew :fx-core:compileKotlin :fx-gles:assembleDebug :sample:assembleDebug --max-workers=1 --console=plain -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` — Kotlin compilation, GLES AAR assembly, and sample APK assembly completed.
- No unit tests or GLSL source syntax checks were run for this update. The Android build compiles the Kotlin strings but does not compile shader source outside the GLES driver. The agent did not run a device visual check.
- User acceptance: CRT and LCD visualizer filters, including the revised dot/slot/aperture mask choices, were marked accepted by the user after Infinimedia review on 2026-12-07.
- Audio oscilloscope, parametric-curve, and plasma generators remain source additions only; no tests, shader syntax checks, or device visual review have been run for them.

## Demoscene fire update (2026-12-07)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew --no-daemon :fx-core:compileKotlin :fx-gles:assembleDebug :sample:assembleDebug --max-workers=1 --console=plain -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` — fx-core Kotlin compilation, GLES AAR assembly, and sample APK assembly completed.
- No unit tests or separate GLSL syntax check were run for this update. The GLES driver shader compilation and fire appearance still need device review.

## Display parameter schema update (2026-12-20)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew :fx-core:test --max-workers=1 --console=plain` — display descriptor regression coverage passed.
- PASS: `python3 scripts/validate-shaders.py` — 20 shader stages validated, including CRT and LCD. This checks source syntax and does not replace GLES driver compilation or device visual acceptance.
- InfiniPlay now uses supported LCD dark-level and CRT phosphor-order parameters. Device rendering remains unverified in this run.

## Portable coverage

FxCoreTest covers parameter ranges/defaults, branch/topological ordering, missing required inputs, cycle rejection, event ID dedup/reset, invalid metadata sanitization, and bounded fixed-step planning. FxPresetJsonTest covers all built-in preset round-trips, graph validation after decode, unsupported schema versions, and unknown-field rejection. These are not GPU shader tests.

## Android/device acceptance still required

On a GLES 3 emulator/device, build the sample and test:
1. Four distinct source quadrants and opposite-corner markers retain expected orientation and crop.
2. Source-only pass-through at equal size preserves opaque and transparent values; test both nearest and linear upscaling.
3. CRT and LCD look distinct at several source/output sizes and rotation values.
4. Water visibly refracts a checker/recognizable image, remains animated with audio off, and differs between calm/rough parameters.
5. Heat-ripple and fire evolve with audio null, stay finite after varied frame intervals, and two nodes remain independent.
6. Alpha/add composition uses separate branch targets and produces expected transparent edges.
7. Resize, seek, pause/resume, repeated start/stop, target budget exhaustion, and context recreation return valid frames/errors without stale output.
8. Record device model, Android, GLES/GLSL versions, output size, graph, observed frame times/FPS, and thermal conditions. No performance target is claimed until measured.

The configured CI workflow compiles JVM tests and Android modules on a hosted Android SDK runner. CI cannot establish GPU visual/device acceptance.

## Stereo pipeline (2026-12-02)

- PASS: `./build.sh --max-workers=1 --console=plain` with SDK36/Termux aapt2
  overrides — 19 portable tests, 3 GLES-module JVM tests, AAR and debug sample APK.
- PASS: `:fx-gles:lintDebug :sample:lintDebug` — no lint errors.
- PASS: `python3 scripts/validate-shaders.py` — 16 stages, including the four
  stereo stages.
- PASS on Android17, Mali-G715 MC7, GLES3.2: `python3 scripts/test-stereo-gles.py`.
  It compiles/links the shipped stereo shaders on the real driver and checks
  packing/unpacking, anaglyph masks, seam clamping, crop/orientation, lens round
  trip, signed bidirectional disparity, synthesized viewpoints, alpha and borders.
- PASS on the same device: `./scripts/test-stereo-android.sh`. This runs the
  actual Kotlin API from the debug sample APK with Android's `app_process`, without
  installation/ADB. It checks conversions, source/output alias rejection, versioned
  caches, viewport boundaries, immutable shutter snapshots from a reused core
  texture, dropped/duplicate frames, resource reuse and GL state restoration on
  texture units0–2. The helper uses a temporary read-only APK copy because Android
  rejects writable DEX containers.
- The real API test exposed an existing raw-string shader-header issue: Mali
  requires `#version` on the first physical line. Shader submission now normalizes
  leading/trailing whitespace, matching the syntax checker. The corrected API
  probe passed.

Portable tests also cover all supported emulator hint paths, 3DS top/bottom versus
stereo distinction, nonzero VB padding, incomplete crops, unsupported core modes,
shutter phase/order/drop handling, elapsed-time tilt filtering, recentering,
invalid/stale events, rotation, lens round trips and resource/parameter limits.

The pbuffer probes establish GPU/API behavior for generated fixtures. The sample
Activity's physical tilt interaction, optical viewer calibration, real game
visuals, emulator-host integration, context recreation and sustained performance
remain unverified. No claim of complete 3D scene reconstruction is made.

Optional test prerequisites: Python3, and `glslangValidator` for syntax checking;
`test-stereo-gles.py` also needs a working EGL/GLES3 implementation. It defaults
to Android's system EGL loader when present; elsewhere set `INFINIFX_EGL_LIBRARY`
to an EGL loader (Mesa software rendering is suitable).
`test-stereo-android.sh` requires Android's `app_process` and the built debug APK;
`INFINIFX_APP_PROCESS` can override its path. These optional GPU tests do not
change the standalone build requirements.


## Water and heat refraction visibility correction (2026-12-07)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew :fx-core:compileKotlin :fx-gles:assembleDebug --no-daemon --max-workers=1 --console=plain -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` — fx-core Kotlin compilation and GLES AAR assembly completed.
- No unit tests or separate GLSL syntax check were run. The new shader gradients still need GLES-driver and on-device visual review.


## Water irregularity update (2026-12-08)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew :fx-core:compileKotlin :fx-gles:assembleDebug --no-daemon --max-workers=1 --console=plain -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` — fx-core compilation and GLES AAR assembly completed.
- No unit tests or separate GLSL syntax check were run. Water appearance and GPU cost remain to be reviewed on device.

## Heat-ripple visibility update (2026-12-08)

- PASS: `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew :fx-core:compileKotlin :fx-gles:assembleDebug --no-daemon --max-workers=1 --console=plain -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` — Kotlin compilation and GLES AAR assembly completed.
- No unit tests or separate GLSL syntax check were run for this update. On-device shader compilation and visual confirmation remain pending.
- PASS (consumer build): InfiniMedia `:assembleDebug` completed against this pinned library revision. No consumer unit tests were run for this update.
