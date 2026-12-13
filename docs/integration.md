# Host integration guidance

No consumer application is imported by this repository. The source dependency is currently unpublished; pin an exact library commit using each host repository's established dependency lock/fetch workflow and use Gradle composite substitution. A Git submodule is suitable only for hosts that already use submodules.

## Standalone source dependency

For a host that uses Git submodules, the library can be added at a declared path:

    git submodule add https://github.com/infiniforge/libinfinifx.git libraries/libinfinifx

For hosts with a source lock and fetch script, declare the repository URL and reviewed commit in that lock, then fetch it into the path used by the composite build. Do not rely on sibling workspace checkouts.

In host settings.gradle.kts:

    includeBuild("libraries/libinfinifx")

In the app module's build.gradle.kts:

    dependencies {
        implementation("io.github.infiniforge.libinfinifx:fx-gles:0.1.0")
    }

The included build substitutes this coordinate with its source project. Pin an explicit reviewed commit; do not depend on a sibling checkout or a Maven artifact claim. fx-gles exposes fx-core transitively. Keep host SDK/AGP settings independent and verify that the composite substitution resolves against the app's Gradle version.

## Infinimedia

Infinimedia pins this source dependency in `dependencies.lock.json` and includes
it as a Gradle composite under `modules/viewer-audio`. Its app-owned
`FxArtworkView` owns a GLES 3 render thread, uploads audio artwork to a host-owned
`GL_TEXTURE_2D`, and draws graph output into a transparent TextureView. The
ordered `FxEffectPipeline` starts with Audio Line Art:
`generator:parametric-curve → generator:oscilloscope →
generator:lightning-spectrum → distort:rotozoom → distort:kaleidoscope`.
Artwork enters only through the app-owned `generator:image`; Media does not
capture the current screen or system wallpaper for use as a source texture.
The wallpaper shown behind fullscreen audio is an Android underlay, outside the
FX graph. Filters before the first generator are currently omitted by Media's
graph builder, even though the editor allows insertion at that position.

The host forwards the existing normalized bands, VU readings, up to 128 signed
waveform samples, BPM estimate, playback-position-derived beat phase, and
available onset events through `AudioFrameMetadata`. The app adapter applies
manual gain or optional smooth auto gain; it does not run a second analyzer.
InfiniFX performs no audio capture or analysis. The selectable text-scroller
built-in currently lacks a host-provided `FxTextInput` in Media, so that stage
cannot render there yet. Static images, animated images, video
(`GL_TEXTURE_EXTERNAL_OES` in the current playback path), ANSI, and ANSI Music
remain on their existing presentation paths. The FX backend accepts
`GL_TEXTURE_2D` only. The player-console `VisualizerView` is not a fallback layer
under the FX surface. No player UI, playback logic, or app source is imported by
the library.
## InfiniPlay

InfiniPlay owns Libretro cadence, source resolution, aspect handling, screen composition, and touch mapping. Its final screen split is app-owned; the libinfinifx output should be placed where InfiniPlay chooses. Never move/scale DS/3DS coordinates in FX.

This library requires GLES 3.0. The current InfiniPlay tree includes GLES2 calls in play_screens.h, so verify the active Libretro EGL version before proposing an integration. A GLES2 context cannot run these shaders. A later integration must choose an explicit ES3-capable final pass or another adapter and test source frame delivery, DS/3DS rectangles, orientation, and touch-to-source mapping. This repository does not replace GLRetroView or add a hidden second renderer.

## InfiniCanvas

InfiniCanvas owns image decoding, edits, document state, authoring, undo/history, and export. A preview adapter can upload an owned preview frame into a 2D texture and render an FX graph into a separate preview target. Do not change source documents or file URIs from this library. Export/readback and reapplication of non-destructive effect parameters are not provided yet; keep a separate effect recipe in app-owned document state until a library render/export contract exists.

## InfiniMesh

InfiniMesh owns 3D parsing, model state, camera, and scene rendering. Current libinfinemesh mesh-android is GLES2-based and texture/material support is planned. A later post-process hook would need a GLES3-compatible scene output texture or explicit copy/interop stage; this library does not parse geometry or change mesh coordinates. Preserve the model viewer's context lifecycle and depth/viewport state.

## InfiniLaunch workspace switches

InfiniLaunch owns swipe input, workspace selection and persistence, widget
visibility, and the lifetime of any captured frames. It has a switch hook
that supplies the outgoing workspace, prepared incoming workspace, and
direction, and commits the workspace immediately by default. A future
transition can use host-supplied textures and monotonic timing to render
the change. At completion or a rendering failure the host can commit the
prepared workspace. Cancellation and lifecycle changes remain host-owned.

## Lifecycle checklist for every host

- Create GlesFxEngine on the rendering thread after the required context is current.
- Retain the source texture and its context until render completes. If a chain starts with a filter or uses the screen as a blend base, supply a separate texture containing the current screen in `FxFrameInput.sourceTexture`.
- Use a separate caller framebuffer/texture target; do not sample a texture while writing into it.
- Pass monotonic render timestamps/delta, source dimensions/orientation/crop, destination viewport, and optional normalized audio metadata.
- Call resize/resetHistory at resize, seek, track change, or pause/resume boundaries as appropriate.
- Close while the creating context is current. Recreate the engine after EGL context loss.
- Handle FxRenderResult.Failure by retaining a valid host frame or bypassing FX; do not block audio or emulation threads.
- Keep display placement and input mapping in the app.

### Oscilloscope and parametric curve generators

A host may pass up to 128 signed normalized time-domain samples through
`AudioFrameMetadata.waveform`. The library does not capture or analyze audio.
`generator:oscilloscope` draws those samples as a transparent waveform trace;
when the waveform is absent, it draws a small synthetic preview. The generic
`generator:parametric-curve` uses normalized low/mid/high energy from the same
snapshot. Both are input-free generators and can be blended over the current
screen or any prior graph output using `composite:blend`.

### Plasma generator

`generator:plasma` is an autonomous full-frame interference field with a
selectable palette, optional low-energy speed modulation, and adjustable layer
opacity. It accepts no image or app-specific metadata and can be used directly
or as the overlay input to `composite:blend`.

### Lightning spectrum visualizer

A host can add an input-free `generator:lightning-spectrum` node, connect it as
the `overlay` branch of a `composite:blend`, and connect the image/filter result
to `base`. Pass the host's current normalized `AudioFrameMetadata.bands` in each
`FxFrameInput`; do not request audio or run analysis from the render thread. The
node output spans the complete render target width. Its graph parameters may be
updated from an app-owned editor; UI and saved-setting policy remain host-owned.
