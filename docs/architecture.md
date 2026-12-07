# Architecture

libinfinifx is a rendering library, not an Android application. It consumes a caller-owned GL_TEXTURE_2D plus an immutable frame snapshot and graph, then draws into a caller-owned framebuffer. It never opens files, decodes images/audio, starts playback, or owns an Activity, Surface, EGL context, or display layout.

    Host app: source texture + clock + optional normalized metadata + graph
                                  |
                        fx-core public API
                                  |
                  graph validation and topological plan
                                  |
                  fx-gles GLES3 pass executor
                    |             |             |
                filters       generators     compositor
                  ____________ reusable target pool ______/
                                  |
                       caller framebuffer / target

## Modules

| Module | Platform | Ownership |
| --- | --- | --- |
| fx-core | JVM, Android-free | Frame/audio metadata, typed parameter descriptors, effect contracts, graph and preset models, graph validation, fixed-step planning, built-in descriptors/preset definitions. |
| fx-gles | Android API 26+, GLES 3.0 | EGL-thread-bound engine, shader compilation/cache, RGBA8 framebuffer/texture pool, built-in effect runtimes, private heat state, bounded schema-v1 JSON codec. |
| sample | Android API 26+, GLES 3.0 | Standalone demonstration Activity, generated asymmetric source fixture, preset selector, synthetic metadata. |

There are no app or sibling-project imports and no runtime library dependencies beyond Android/GLES and fx-core. Android SDK and Gradle plugins are build-time dependencies. No Maven artifact is published.

## Host data and effect discovery

The host chooses and supplies the current data, such as an image texture, text frame, normalized audio analysis, or namespaced modulation channels. It owns source selection and timestamps. InfiniFX owns reusable generation, filtering, and compositing: text frames can be rendered by `generator:text-scroller`, images can enter filters, and audio/channels can modulate built-ins that declare those interests. The portable `BuiltinFx.availableFilters` and `BuiltinFx.availableGenerators` lists are derived from the central descriptor registry for host-side effect browsers. Adding a built-in descriptor makes it discoverable to consumers; the GLES backend also needs its matching runtime implementation.

## Graph model and execution

The graph is a DAG of at most 64 nodes and 128 connections. The synthetic node ID source denotes the caller's input texture. Each effect has one color output and named input ports. An explicit connection supplies that port from a prior node; it takes precedence over fallback behavior. Built-in image ports and the blend `base` port fall back to the caller source when unconnected. This lets a filter start from a host-supplied current-screen snapshot, while downstream filters process the previous node's output. The blend `overlay` port remains required. Nodes are topologically sorted; graph links, not list order, determine execution. Unknown effects/parameters, missing non-fallback or duplicate ports, cycles, missing output, dangling nodes, and output nodes that feed later nodes fail validation before GPU work.

Generators allocate an output from supplied frame data without consuming the preceding node. To layer a generated visual over the previous chain or current screen, connect it to `composite:blend`'s `overlay` and connect the prior image to `base`; when `base` is unconnected, it uses the caller source. Transformers read their connected or fallback image and write a distinct output. No pass samples from the texture attached to its output. Intermediate resources are released to the pool after their final consumer. The output node writes directly to the host target. A source-only graph uses one copy shader and no pooled target.

Node runtimes are keyed by graph node ID and effect ID. Heat-ripple and fire instantiate separate simulation textures per node. They do not share a singleton or read each other's fields. The graph is the only mechanism for routing pixels between effects.

## Lifecycle and compatibility choices

GLES 3.0 is the first backend because the library needs fullscreen-triangle shaders, integer texture formats, and reliable FBO support. The engine captures the creating EGL context and thread. Calls must run there. Context loss requires a new engine; no app context is created or retained on behalf of a consumer.

Targets and simulation fields use RGBA8. This avoids a float renderability dependency, at the cost of clipping and 8-bit field precision. A bounded 128 MiB default pool holds reusable per-frame surfaces and retained history fields. The pool checks the queried maximum texture size and reports a resource failure rather than growing without limit.

Frame geometry carries source crop/orientation and destination placement. The engine maps source UVs from bottom-left normalized GL coordinates and applies the destination display rectangle inside the requested framebuffer viewport. The host remains responsible for selecting the display rectangle from pixel aspect ratio, emulator screen layout, and its own letterbox policy.

## Deliberate omissions

There is no general visual-programming editor, user GLSL, shader hot reload, shared mutable simulation, temporal CRT phosphor or LCD ghost history, arbitrary layer stacks beyond explicit graph nodes, GPU timestamp query API, export/readback pipeline, or GLES2/Vulkan/AGSL backend. An Infinimedia artwork/static-image host adapter now consumes the public API; other application integrations remain separate and require runtime acceptance.

## Stereo input and presentation

See [stereoscopic images](stereoscopic-images.md) for the separate public
conversion/capture APIs, accelerometer controller, emulator-mode detection,
resource ownership and depth-estimation limits. These APIs can feed the ordinary
effect graph through an app-owned texture. Existing graph/preset schemas remain
compatible. Stereo rendering preserves texture units 0–2 as well as the common
GL state documented above.
