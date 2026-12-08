# Simulation and field semantics

Simulation state belongs to a graph node runtime. Two heat-ripple/fire nodes receive separate RGBA8 texture pairs and independent clocks even when they use the same effect ID. There is no shared heat singleton, wind field, lightning field, or cross-effect mutation API.

## Heat-ripple field

Heat-ripple uses two private RGBA8 textures at a square 64–512 resolution (default 128). Channels are:

- R: nonnegative temperature/energy in [0,1].
- G: encoded horizontal velocity, where .5 is zero and values near 0/1 encode bounded negative/positive drift.
- B: encoded vertical velocity with the same .5 neutral point; positive means upward in GL coordinates.
- A: bounded density proxy, currently equal to temperature.

Each fixed step uses a stable advection/cooling approximation:

    advected = sample(previousField, uv - velocity * 0.12)
    temperature = max(0, advected.temperature * exp(-cooling * dt)
                         + (bottomSource + onsetBurst) * dt)
    velocityX = clamp(dampedVelocityX + seededNoise * turbulence * dt, -0.08, 0.08)
    velocityY = clamp(dampedVelocityY + temperature * buoyancy * dt, -0.02, 0.16)

Heat-ripple uses a bounded source band at the lower edge with seeded variation across vents. Heat is advected upward, cools exponentially, and clamps to finite RGBA8 ranges. This heat-ripple model has no explicit diffusion solver or smoke channel; the A channel is reserved for a future density field. Edges clamp to the field boundary.

Steps are 1/60 second. Fractional time is accumulated; at most four steps run per render. A backwards/repeated timestamp resets history. A gap above 500 ms clears the field and skips catch-up instead of integrating a large delta. Hosts should supply a monotonic presentation/render clock. SEEK, TRACK_CHANGED, PAUSED, RESUMED, SOURCE_RESIZED, and RESET can be delivered through resetHistory.

Audio lowEnergy raises heat-ripple's source and fire's randomized flame source through audioGain. A unique onset event ID no older than 250 ms injects a bounded one-step fuel burst; Fire places that burst in a short-lived source jet. Fire uses a separate cellular heat update: every fixed step samples a weighted group of cells below, applies cooling, and adds time-varying horizontal sway and per-cell flicker. The changing lower source row feeds irregular tongues upward, then a warm color ramp renders the heat field as a transparent layer.

Fire's buoyancy parameter controls how far heat advances upward each step, so plume height can change without raising brightness or fuel. Its audioLift parameter uses live RMS, peak, low/mid/high band levels and fresh onset strength to increase that rise each frame, independently from audioGain. Its turbulence parameter controls lateral breakup and flicker. Each node runtime uses its own FxEventCursor, so reusing one metadata snapshot does not retrigger fuel bursts or onset lifts; resetHistory clears that cursor. Without audio, the randomized source continues at base heat and rise, so the effect remains animated.

Heat-ripple combines the simulated temperature gradient with an aspect-correct, moving multiscale noise gradient. The field makes the shimmer stronger around the lower heat plume; the moving noise keeps refraction visible while the low-resolution simulation evolves. UV displacement is clamped to the refraction parameter. It refracts the connected image input; missing image input is an error, never a false-color replacement. Fire owns a separate cellular heat field and does not depend on a heat-ripple or another fire node.

## Water surface

Water refraction builds an analytic 2D height field in the fragment shader instead of retaining a wave-equation texture. Several oriented waves at different scales and speeds combine with smooth, moving value noise that domain-warps the waves and breaks up their parallel crests. The irregularity parameter controls this noise; zero restores the regular wave field. The shader evaluates the warped height slope analytically, including the warp Jacobian, so bounded gradient displacement is independent of source resolution. Depth, scale, roughness, speed and distortion are independent parameters. Edge sampling clamps to the image. Caustic-style light is optional and low intensity.

The water field is autonomous: wave phase advances from deltaTimeSeconds, capped to 100 ms per draw. Missing audio is normal. Optional lowEnergy/onset modulation is multiplied by audioGain, whose default zero disables audio response. This is a procedural approximation, not a physical fluid model or a blue-tinted overlay. A damped ping-pong wave equation is a future implementation behind the same water effect ID.

## Determinism and limits

Given the same frame timestamps/deltas, metadata snapshots, randomSeed, graph, parameters, and backend, procedural fields are repeatable within device floating-point differences. No bit-identical output across GPU vendors is promised. Simulation targets count against the engine's bounded RGBA8 allocation budget. Raising simulationSize to 512 uses two 512-square textures per node; multiple nodes multiply that cost.
