# Public API

Package root: org.infiniforge.fx.api. The GLES backend is org.infiniforge.fx.gles. This page describes implemented signatures and ownership.

## Frame and texture contracts

FxTexture(name, width, height, target, alphaMode, colorEncoding, sampling, uvRect, orientationDegrees) describes an existing nonzero texture name. The host owns creation/deletion and must keep it alive through render. Only TEXTURE_2D is accepted by the current backend. Frame geometry overrides the texture's uvRect/orientationDegrees for the primary source. When a chain starts with a filter or an unconnected blend base, the host may supply a snapshot of the current screen here. Capture/copy that screen into a separate 2D texture; the library never samples the framebuffer it is writing.

FxFrameInput(presentationTimeNanos, deltaTimeSeconds, frameIndex, geometry, sourceTexture, audio, channels, workingColorSpace, randomSeed, text, onsetEpoch, triggerObserver) is one immutable-by-convention frame snapshot. The constructor rejects negative timestamps/frame indices, invalid delta, nonpositive dimensions, and source-size mismatch. presentationTimeNanos is a monotonic nanosecond render/presentation clock. Advance it when the host wants temporal effects to evolve, even when the image pixels are static. deltaTimeSeconds is bounded by each time-based effect; the water effect uses it for autonomous animation.

`FxTextInput(value, positionSeconds, durationSeconds)` is optional host-supplied text and item timeline data for text-aware generators. `generator:lightning-spectrum` consumes up to 16 normalized audio bands. `generator:oscilloscope` consumes up to 128 signed waveform samples normalized to [-1,1] from the same immutable `FxFrameInput.audio` snapshot; no live analyzer or subscription is created. Hosts may omit waveform samples, in which case the oscilloscope draws its small idle trace. It contains no player, view, bitmap, or Android UI state. Hosts choose and supply the current source data through the independent `sourceTexture`, `text`, `audio`, and namespaced `channels` frame fields; InfiniFX owns processing and rendering.

FxGeometry includes source/destination dimensions, positive pixelAspectRatio, orientation 0/90/180/270, contentRect and displayRect. FxRect uses normalized GL coordinates with origin at the lower-left. contentRect crops the source; orientation rotates it clockwise by the supplied angle in the shader mapping. displayRect places the result inside the target viewport. The engine does not decide emulator screen layout or fit policy.

FxRenderTarget(framebufferName, width, height, attachedTextureName, alphaMode, colorEncoding, viewport) is caller-owned. Framebuffer name 0 is allowed. Dimensions must equal frame destination size. Supplying attachedTextureName enables an early source/output alias check; always supply it when the attachment is known.

## Graph, descriptors, and values

Built-in display effects validate named parameters against their public descriptor schema. LCD accepts `grayscaleDarkColor` and `grayscaleLightColor`, retaining the legacy `grayscaleTint` parameter in its schema; CRT accepts RGB or BGR phosphor order. Hosts can validate parameter maps with `FxGraphValidator.validateParameters` before rendering so an unsupported name is caught at the integration boundary.

- FxEffectDescriptor: stable namespaced ID and descriptor version, title/description/category, input ports, metadata interests, history/capability/pass-count hints, determinism flag, and typed parameter schema.
- FxNode: ID, effect ID, parameter overrides, and enabled flag.
- FxConnection(fromNodeId, toNodeId, inputPort): source-to-port edge. The source node ID is source. Explicit links take precedence; an unconnected port marked `fallbackToSource` receives the frame source texture. Built-in image/filter ports use this fallback, as does `composite:blend`'s `base` port.
- FxGraph(name, nodes, connections, outputNodeId): DAG with bounded node/edge counts. Output must be a sink; every node must contribute to it.
- FxParameterValue: FloatValue, IntValue, BoolValue, EnumValue, or VectorValue. A vector default defines its component count; declared minimum/maximum bounds apply to each component.
- FxPreset(name, description, graph, schemaVersion): preset schema version is not package version.
- `BuiltinFx.descriptors` / `BuiltinFx.byId` expose all built-ins. `BuiltinFx.availableFilters` lists transformer/display effects, and `BuiltinFx.availableGenerators` lists generators; both derive from the central descriptor registry. `BuiltinPresets.all` exposes the preset registry.

FxGraphValidator.validate(graph, descriptors) returns FxExecutionPlan or throws FxGraphValidationException with diagnostics. validateParameters(descriptor, values) fills omitted values from defaults and rejects unknown names, wrong types, non-finite values, or values outside declared ranges.

A filter connected to another node processes that node's rendered output. If its `image` input has no link, it processes the host source texture instead. This lets a chain begin with a filter over the current screen; the host must provide that screen snapshot in `FxFrameInput.sourceTexture`. Generators produce their own visual output from frame data. To draw a generated visual over the previous chain or current screen, connect both to `composite:blend`; its unconnected `base` falls back to the host source.

```kotlin
val graph = FxGraph(
    name = "screen-with-spectrum",
    nodes = listOf(
        FxNode("spectrum", "generator:lightning-spectrum"),
        FxNode("blend", "composite:blend"),
        FxNode("crt", "display:crt"),
    ),
    connections = listOf(
        FxConnection("spectrum", "blend", "overlay"),
        FxConnection("blend", "crt", "image"),
    ),
    outputNodeId = "crt",
)
```

Here the blend uses the current screen as its base, places the spectrum over it, and passes that result to CRT. Graph links determine the order; node-list order does not.

FxEventCursor accepts each monotonically increasing host event ID once and can be reset at a track/seek boundary. Built-in heat, fire and beat-lightning nodes use independent cursors. Changing `onsetEpoch` invalidates beat-lightning history without resetting the rest of the graph. The optional `triggerObserver` receives per-node beat-lightning decisions on the render thread.

## Engine lifecycle

    val engine = GlesFxEngine(renderTargetBudgetBytes = 128L * 1024L * 1024L)
    val frame = FxFrameInput(
        presentationTimeNanos = monotonicNanos,
        deltaTimeSeconds = deltaSeconds,
        frameIndex = frameNumber,
        geometry = FxGeometry(sourceW, sourceH, outputW, outputH),
        sourceTexture = FxTexture(textureName, sourceW, sourceH),
        audio = optionalAudioSnapshot,
        randomSeed = seed,
    )
    val result = engine.render(BuiltinPresets.all.getValue("water-over-image").graph,
        frame, FxRenderTarget(framebufferName, outputW, outputH, attachedTextureName))
    engine.resize(outputW, outputH)
    engine.resetHistory(FxDiscontinuity.SEEK)
    engine.close()

The `lightning-spectrum` preset is a source-independent transparent generator. Blend its output over an image with `composite:blend`; its `gain`, `maxHeight`, `barGap`, `glow`, and `idleHeight` parameters can be edited at runtime or stored in JSON.

For a text generator, supply text and the selected item's timeline in the frame:

    val frame = FxFrameInput(
        presentationTimeNanos = monotonicNanos,
        deltaTimeSeconds = deltaSeconds,
        frameIndex = frameNumber,
        geometry = FxGeometry(1, 1, outputW, outputH),
        text = FxTextInput("The Meditator", positionSeconds = itemPosition, durationSeconds = itemDuration),
    )

Render the `text-scroller` preset to the caller's transparent target. Supplying item duration enables the end title window; without it, the title appears only at the start.

Construct GlesFxEngine only after a GLES 3 context is current. render, resize, resetHistory, updateParameters, and close must use that same current context on the creating thread. No method switches contexts or schedules GL work. The caller owns the EGL lifecycle.

render returns FxRenderResult.Success or Failure(code, message, nodeId). Validation and device errors do not crash the host. Shader compile/link failures include the driver log. updateParameters applies partial typed values to a node after that graph has been rendered once. The override persists until the node leaves the active graph or changes effect ID; it does not mutate the graph/preset object.

resize requires positive dimensions within the queried maximum and resets effect histories. resetHistory(SEEK/TRACK_CHANGED/PAUSED/RESUMED/RESET) resets private state according to effect policy. CONTEXT_LOST abandons names without GL deletion and makes that engine unusable; create another engine after recreating the context. close must run while the original context is current.

## Preset JSON

FxPresetJson is in fx-gles because it uses Android's org.json. encode(FxPreset): String and decode(String): FxPreset support schema version 1 only. Size is limited to 256 Ki characters, node count 64, edge count 128, vector length 1–4. Decoding checks structure and schema; run FxGraphValidator against BuiltinFx.byId before execution. See [presets](presets.md).

### Lightning generators

The lightning generators emit transparent layers. Each strike keeps a seeded
channel through the stepped leader, reverse return stroke, and afterglow.

- `generator:lightning-bolt` takes normalized `start` and `end` X/Y vectors,
  with Y increasing from the bottom. It uses `periodSeconds` and the frame clock
  for automatic repetition. A host can send `FxLightningStrike.AGE_CHANNEL`
  (`fx.lightning.ageSeconds`) in `FxFrameInput.channels` to sample a single
  strike. Set the channel to zero at strike start, advance in seconds, and
  change `randomSeed` for a new path. Negative ages yield a clear layer.
  Identical endpoints yield a clear layer. `reflash` adds a weaker return
  stroke on the same path.
- `generator:lightning-spectrum` maps up to 16 normalized audio bands from low
  to high frequency. `gain` scales the band levels, `maxHeight` scales their
  height, `barGap` adjusts spacing, `glow` controls the halo, and `idleHeight`
  sets the floor and missing-data preview. Set `idleHeight` to zero to let
  silent bands fade out. The optional `fx.palette.count` and
  `fx.palette.color.<index>.<r|g|b>` channels specify up to eight sRGB colors.
- `generator:lightning-beat` starts a strike at new endpoints when it receives
  an onset. The estimated phase wrap supplies a fallback during active audio
  when recent onsets are unavailable. Repeated event IDs are consumed once
  per node. Reset history at track changes and seeks.

The standalone and beat generators take `afterglowColor` in linear RGB,
`afterglowSeconds`, and `glow`. `FxLightningStrike.sample` exposes the same
leader and return timing to code that needs to sample strike phases directly.

## Stereo input and presentation

See [stereoscopic images](stereoscopic-images.md) for the separate public
conversion/capture APIs, accelerometer controller, emulator-mode detection,
resource ownership and depth-estimation limits. These APIs can feed the ordinary
effect graph through an app-owned texture. Existing graph/preset schemas remain
compatible. Stereo rendering preserves texture units 0–2 as well as the common
GL state documented above.


`display:lcd` version 4 also accepts `grayscaleDarkColor` and `grayscaleLightColor`, linear-RGB endpoint colors for quantized monochrome pixels. Light panel gaps use the light endpoint; dark gaps use the dark endpoint. `grayscaleTint` remains available for older graphs.

`display:crt` accepts `subpixelOrder` (`rgb` or `bgr`) in addition to triad orientation.
