# Roadmap and acceptance state

Status date: 2026-12-08.

| Milestone | Source implementation | Acceptance |
| --- | --- | --- |
| P0 portable contracts | Complete: immutable frame/audio snapshots, typed descriptors, bounded graph models, preset models, graph validation, fixed-step planner, tests. | JVM tests pass on JDK 21 targeting JVM 17. |
| P0 GLES pass-through/resource engine | Implemented and Android-compiled: GLES 3.0 context/thread binding, shader cache, 2D texture copy, graph executor, target pool, state restore, bounded failures, sample Activity. | Local AAR/APK assembly passed. Pass-through pixel correctness, resource reuse/leaks, alpha/UV on a GPU, and sample runtime are not verified on device. |
| P1 composition and display | Implemented in source: alpha/add compositor, output-space CRT phosphor masks, logical-resolution LCD quantization, generic rotozoom, kaleidoscope, text scroller, audio-driven lightning-spectrum, waveform oscilloscope, parametric-curve, and plasma generators, runtime parameter overrides, and thirteen preset graphs. | CRT/LCD display filters were visually accepted by the user in Infinimedia on 2026-12-07. Other shader appearance remains unverified on device. LCD ghosting and CRT phosphor history remain deferred. |
| P1 refraction/simulation/audio | Implemented in source: procedural multiscale water refraction; node-local heat-ripple and cellular-fire simulations; optional normalized audio/onset input and per-node event dedup. | The 2026-12-08 heat-ripple update passed fx-core compilation and GLES AAR assembly; no unit tests or separate GLSL syntax check were run for it. Heat-ripple visual acceptance and heat stability remain pending GLES execution. Water is analytic, not ping-pong wave simulation. |
| P2 polish | Planned: temporal CRT/LCD response, additional mask variants, GPU timing, allocation diagnostics, preset migrations, richer edge/layer options, readback/export contract, additional generators. | Not started. |
| App integrations | Infinimedia has an ordered Audio Line Art generator/filter chain, saved presets, and a GLES host adapter. The app pins libinfinifx commit `a32a67e68410844165e9885e8a2f58147ec8460e`; full `:assembleDebug` passed on 2026-12-08. | No device visual acceptance or shader-driver compilation was performed for the heat-ripple update. InfiniPlay, InfiniCanvas, and InfiniMesh remain separate future integrations. |

Do not claim “device-ready,” frame rate, hardware accuracy, or shader correctness from source inspection. The next integration task is a device acceptance pass for the Infinimedia artwork pipeline, including heat-ripple and water-refraction appearance, followed by broader host validation.

The 2026-12-08 verification also assembled Infinimedia's debug APK against the
pinned library revision. No separate GLSL syntax check or device review was run
for the heat-ripple update; shader-driver behavior and visual acceptance remain
unverified.
