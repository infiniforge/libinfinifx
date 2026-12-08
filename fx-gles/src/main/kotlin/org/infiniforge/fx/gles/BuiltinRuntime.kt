package org.infiniforge.fx.gles

import org.infiniforge.fx.api.*

internal interface FxEffectRuntime : AutoCloseable {
    fun render(frame: FxFrameInput, inputs: Map<String, FxTexture>, output: FxRenderTarget, parameters: Map<String, FxParameterValue>)
    fun reset(reason: FxDiscontinuity)
    override fun close()
}

internal class BuiltinRuntime(
    private val effectId: String,
    private val passes: GlesPassRenderer,
    private val surfaces: SurfacePool,
) : FxEffectRuntime {
    private val heat: HeatSimulation? = if (effectId == "distort:heat-ripple" || effectId == "generator:fire") {
        HeatSimulation(passes, surfaces)
    } else null
    private var waterTimeSeconds = 0f
    private var rotozoomTimeSeconds = 0f
    private var rotozoomSmoothedBass = 0f
    private var rotozoomBeatMix = 0f
    private val textScrollerTextures: TextScrollerTextures? =
        if (effectId == "generator:text-scroller") TextScrollerTextures(surfaces) else null
    private var textScrollTimeSeconds = 0f

    override fun render(
        frame: FxFrameInput,
        inputs: Map<String, FxTexture>,
        output: FxRenderTarget,
        parameters: Map<String, FxParameterValue>,
    ) {
        val image = inputs["image"]
        when (effectId) {
            "core:passthrough" -> passes.draw(FxShaders.COPY, output, listOf(image ?: error("Missing image input")), mapOf("uInput" to 0))
            "display:crt" -> {
                val p = parameters
                val mask = when (p.enum("mask")) {
                    "aperture_grille" -> 1
                    "shadow_mask" -> 2
                    "slot_mask" -> 3
                    else -> 0
                }
                val orientation = if (p.enum("orientation") == "vertical") 0 else 1
                val outputSize = floatArrayOf(
                    (output.width * (output.viewport.right - output.viewport.left)).coerceAtLeast(1f),
                    (output.height * (output.viewport.top - output.viewport.bottom)).coerceAtLeast(1f),
                )
                passes.draw(FxShaders.CRT, output, listOf(image ?: error("Missing image input")), mapOf(
                    "uInput" to 0,
                    "uOutputSize" to outputSize,
                    "uMaskStrength" to p.float("maskStrength"),
                    "uMaskPitch" to p.float("maskPitch"),
                    "uMask" to mask,
                    "uOrientation" to orientation,
                ))
            }
            "display:lcd" -> {
                val p = parameters
                val mode = if (p.enum("mode") == "grayscale") 0 else 1
                val layout = when (p.enum("subpixelLayout")) {
                    "rgb_vertical" -> 1
                    "bgr_vertical" -> 2
                    "rgb_horizontal" -> 3
                    "bgr_horizontal" -> 4
                    else -> 0
                }
                val tint = p.vector("grayscaleTint")
                val outputSize = floatArrayOf(
                    (output.width * (output.viewport.right - output.viewport.left)).coerceAtLeast(1f),
                    (output.height * (output.viewport.top - output.viewport.bottom)).coerceAtLeast(1f),
                )
                passes.draw(FxShaders.LCD, output, listOf(image ?: error("Missing image input")), mapOf(
                    "uInput" to 0,
                    "uLogicalSize" to floatArrayOf(p.int("logicalWidth").toFloat(), p.int("logicalHeight").toFloat()),
                    "uOutputSize" to outputSize,
                    "uGrayscaleTint" to floatArrayOf(tint[0], tint[1], tint[2]),
                    "uMode" to mode,
                    "uGrayscaleBits" to p.enum("grayscaleBits").toInt(),
                    "uColorBits" to p.enum("colorBits").toInt(),
                    "uSubpixelLayout" to layout,
                    "uPixelGap" to p.float("pixelGap"),
                    "uPixelGapTone" to if (p.enum("pixelGapTone") == "lightest") 1 else 0,
                ))
            }
            "distort:rotozoom" -> {
                val p = parameters
                rotozoomTimeSeconds = (rotozoomTimeSeconds + frame.deltaTimeSeconds.coerceIn(0f, 0.1f)) % 600f
                val deltaSeconds = frame.deltaTimeSeconds.coerceIn(0f, 0.1f)
                val bass = frame.audio?.lowEnergy ?: 0f
                val attackSeconds = 0.10f
                val releaseSeconds = 0.36f
                val responseSeconds = if (bass > rotozoomSmoothedBass) attackSeconds else releaseSeconds
                val smoothing = 1f - kotlin.math.exp(-deltaSeconds / responseSeconds)
                rotozoomSmoothedBass += (bass - rotozoomSmoothedBass) * smoothing
                val beatPhase = frame.audio?.beatPhase
                val beatTarget = if (beatPhase == null) 0f else 1f
                val beatMixSeconds = if (beatTarget > rotozoomBeatMix) 0.8f else 0.35f
                val beatMixSmoothing = 1f - kotlin.math.exp(-deltaSeconds / beatMixSeconds)
                rotozoomBeatMix += (beatTarget - rotozoomBeatMix) * beatMixSmoothing
                val beatPulse = beatPhase?.let {
                    0.5f + 0.5f * kotlin.math.cos(it * (2f * Math.PI.toFloat()))
                } ?: 0f
                val combinedPulse = rotozoomSmoothedBass * (1f - rotozoomBeatMix) + beatPulse * rotozoomBeatMix
                val audioPulse = (combinedPulse * p.float("audioGain")).coerceIn(0f, 1f)
                val edge = when (p.enum("edgeMode")) { "repeat" -> 1; "mirror" -> 2; else -> 0 }
                passes.draw(FxShaders.ROTOZOOM, output, listOf(image ?: error("Missing image input")), mapOf(
                    "uInput" to 0,
                    "uTime" to rotozoomTimeSeconds,
                    "uZoom" to p.float("zoom"),
                    "uZoomPulse" to p.float("zoomPulse"),
                    "uRotationSpeed" to p.float("rotationSpeed"),
                    "uAudioPulse" to audioPulse,
                    "uEdgeMode" to edge,
                ))
            }
            "distort:kaleidoscope" -> {
                val p = parameters
                val edge = when (p.enum("edgeMode")) { "repeat" -> 1; "mirror" -> 2; else -> 0 }
                passes.draw(FxShaders.KALEIDOSCOPE, output, listOf(image ?: error("Missing image input")), mapOf(
                    "uInput" to 0,
                    "uSegments" to p.int("segments"),
                    "uRotation" to p.float("rotation"),
                    "uZoom" to p.float("zoom"),
                    "uEdgeMode" to edge,
                ))
            }
            "distort:water-refraction" -> {
                val p = parameters
                val audio = frame.audio
                val age = audio?.onsetEvents.orEmpty().maxOfOrNull {
                    ((frame.presentationTimeNanos - it.timestampNanos).coerceAtLeast(0L) / 1_000_000_000f)
                        .let { seconds -> if (seconds <= 0.35f) it.strength * kotlin.math.exp(-seconds * 7f) else 0f }
                } ?: 0f
                val energy = ((audio?.lowEnergy ?: 0f) * 0.55f + age * 0.45f) * p.float("audioGain")
                waterTimeSeconds = (waterTimeSeconds + frame.deltaTimeSeconds.coerceIn(0f, 0.1f) * p.float("waveSpeed")) % 600f
                val time = waterTimeSeconds
                passes.draw(FxShaders.WATER, output, listOf(image ?: error("Missing image input")), mapOf(
                    "uInput" to 0,
                    "uInputSize" to floatArrayOf(frame.geometry.orientedSourceWidth.toFloat(), frame.geometry.orientedSourceHeight.toFloat()),
                    "uTime" to time,
                    "uDepth" to p.float("depth"),
                    "uScale" to p.float("waveScale"),
                    "uRoughness" to p.float("roughness"),
                    "uIrregularity" to p.float("irregularity"),
                    "uDistortion" to p.float("distortion"),
                    "uCaustics" to if (p.bool("caustics")) 1 else 0,
                    "uAudio" to energy.coerceIn(0f, 1f),
                ))
            }
            "distort:heat-ripple" -> {
                val sim = heat ?: error("Heat simulation was not prepared")
                sim.render(frame, inputs, output, parameters, fire = false)
            }
            "generator:fire" -> {
                val sim = heat ?: error("Fire simulation was not prepared")
                sim.render(frame, inputs, output, parameters, fire = true)
            }
            "generator:lightning-spectrum" -> {
                val bands = frame.audio?.bands.orEmpty()
                fun bandGroup(start: Int) = FloatArray(4) { index -> bands.getOrNull(start + index) ?: 0f }
                val hasBands = bands.isNotEmpty()
                val time = (frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f
                val seedBits = frame.randomSeed xor (frame.randomSeed ushr 32)
                val seed = (seedBits and 0xffffL) / 65535f
                passes.draw(LightningSpectrumShader.LIGHTNING_SPECTRUM, output, emptyList(), mapOf(
                    "uBands0" to bandGroup(0),
                    "uBands1" to bandGroup(4),
                    "uBands2" to bandGroup(8),
                    "uBands3" to bandGroup(12),
                    "uBandCount" to minOf(16, bands.size),
                    "uAudioPresent" to if (hasBands) 1 else 0,
                    "uTime" to time,
                    "uSeed" to seed,
                    "uGain" to parameters.float("gain"),
                    "uMaxHeight" to parameters.float("maxHeight"),
                    "uBarGap" to parameters.float("barGap"),
                    "uGlow" to parameters.float("glow"),
                    "uIdleHeight" to parameters.float("idleHeight"),
                    "uOutputAlphaMode" to when (output.alphaMode) {
                        FxAlphaMode.OPAQUE -> 0
                        FxAlphaMode.STRAIGHT -> 1
                        FxAlphaMode.PREMULTIPLIED -> 2
                    },
                    "uOutputColorEncoding" to when (output.colorEncoding) {
                        FxColorEncoding.LINEAR -> 0
                        FxColorEncoding.SRGB -> 1
                        FxColorEncoding.UNKNOWN -> 2
                    },
                ))
            }
            "generator:oscilloscope" -> {
                val audio = frame.audio
                val waveform = audio?.waveform.orEmpty()
                val packedWaveform = FloatArray(AudioFrameMetadata.MAX_WAVEFORM_SAMPLES) { waveform.getOrNull(it) ?: 0f }
                val color = parameters.vector("color")
                val outputSize = floatArrayOf(
                    (output.width * (output.viewport.right - output.viewport.left)).coerceAtLeast(1f),
                    (output.height * (output.viewport.top - output.viewport.bottom)).coerceAtLeast(1f),
                )
                val time = (frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f
                passes.draw(FxShaders.OSCILLOSCOPE, output, emptyList(), mapOf(
                    "uWaveform[0]" to packedWaveform,
                    "uWaveformCount" to waveform.size.coerceAtMost(AudioFrameMetadata.MAX_WAVEFORM_SAMPLES),
                    "uOutputSize" to outputSize,
                    "uColor" to floatArrayOf(color[0], color[1], color[2]),
                    "uTime" to time,
                    "uAmplitude" to parameters.float("amplitude"),
                    "uLineWidth" to parameters.float("lineWidth"),
                    "uGlow" to parameters.float("glow"),
                    "uIdleFrequency" to parameters.float("idleFrequency"),
                ))
            }
            "generator:parametric-curve" -> {
                val color = parameters.vector("color")
                val audio = frame.audio
                val outputSize = floatArrayOf(
                    (output.width * (output.viewport.right - output.viewport.left)).coerceAtLeast(1f),
                    (output.height * (output.viewport.top - output.viewport.bottom)).coerceAtLeast(1f),
                )
                val time = (frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f
                passes.draw(FxShaders.PARAMETRIC_CURVE, output, emptyList(), mapOf(
                    "uOutputSize" to outputSize,
                    "uColor" to floatArrayOf(color[0], color[1], color[2]),
                    "uTime" to time,
                    "uLowEnergy" to (audio?.lowEnergy ?: 0f),
                    "uMidEnergy" to (audio?.midEnergy ?: 0f),
                    "uHighEnergy" to (audio?.highEnergy ?: 0f),
                    "uRadius" to parameters.float("radius"),
                    "uAmplitude" to parameters.float("amplitude"),
                    "uSpeed" to parameters.float("speed"),
                    "uAudioGain" to parameters.float("audioGain"),
                    "uLineWidth" to parameters.float("lineWidth"),
                    "uGlow" to parameters.float("glow"),
                    "uLobes" to parameters.int("lobes"),
                ))
            }
            "generator:plasma" -> {
                val palette = when (parameters.enum("palette")) { "warm" -> 1; "cool" -> 2; else -> 0 }
                val time = (frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f
                passes.draw(FxShaders.PLASMA, output, emptyList(), mapOf(
                    "uTime" to time,
                    "uScale" to parameters.float("scale"),
                    "uSpeed" to parameters.float("speed"),
                    "uAudio" to (frame.audio?.lowEnergy ?: 0f),
                    "uAudioGain" to parameters.float("audioGain"),
                    "uOpacity" to parameters.float("opacity"),
                    "uPalette" to palette,
                ))
            }
            "generator:text-scroller" -> {
                val content = frame.text ?: error("Text scroller requires FxFrameInput.text")
                val textures = textScrollerTextures ?: error("Text scroller textures were not prepared")
                val family = parameters.enum("fontFamily")
                val main = textures.main(content.value, family, output.height, parameters.float("size"))
                val label = textures.label(family, output.height)
                textScrollTimeSeconds = (textScrollTimeSeconds + frame.deltaTimeSeconds.coerceIn(0f, 0.1f)) % 600f
                val window = parameters.float("labelDurationSeconds")
                val showAtEnd = content.durationSeconds?.let {
                    content.positionSeconds <= it && it - content.positionSeconds <= window
                } ?: false
                val showLabel = content.positionSeconds <= window || showAtEnd
                val scrollOffset = (textScrollTimeSeconds * parameters.float("scrollSpeed")) % main.width
                passes.draw(FxShaders.TEXT_SCROLLER, output, listOf(main, label), mapOf(
                    "uMain" to 0,
                    "uLabel" to 1,
                    "uMainSize" to floatArrayOf(main.width.toFloat(), main.height.toFloat()),
                    "uLabelFraction" to floatArrayOf(label.width.toFloat() / output.width, label.height.toFloat() / output.height),
                    "uOutputSize" to floatArrayOf(output.width.toFloat(), output.height.toFloat()),
                    "uAngle" to parameters.float("angle"),
                    "uScrollOffset" to scrollOffset,
                    "uLabelVisible" to if (showLabel) 1 else 0,
                ))
            }
            "composite:blend" -> {
                val p = parameters
                val base = inputs["base"] ?: error("Missing base input")
                val overlay = inputs["overlay"] ?: error("Missing overlay input")
                passes.draw(FxShaders.BLEND, output, listOf(base, overlay), mapOf(
                    "uBase" to 0, "uOverlay" to 1,
                    "uOpacity" to p.float("opacity"),
                    "uMode" to if (p.enum("mode") == "add") 1 else 0,
                ))
            }
            else -> error("No GLES runtime is registered for '$effectId'")
        }
    }

    override fun reset(reason: FxDiscontinuity) {
        heat?.reset(reason)
        rotozoomSmoothedBass = 0f
        rotozoomBeatMix = 0f
        if (reason != FxDiscontinuity.PAUSED) {
            waterTimeSeconds = 0f
            rotozoomTimeSeconds = 0f
            textScrollTimeSeconds = 0f
        }
    }
    override fun close() {
        heat?.close()
        textScrollerTextures?.close()
    }
}

private class HeatSimulation(
    private val passes: GlesPassRenderer,
    private val pool: SurfacePool,
) : AutoCloseable {
    private var size = 0
    private var read: FxSurface? = null
    private var write: FxSurface? = null
    private val clock = FxFixedStepClock(stepSeconds = 1f / 60f, maxSteps = 4, discontinuitySeconds = 0.5f)
    private val eventCursor = FxEventCursor()

    fun render(
        frame: FxFrameInput,
        inputs: Map<String, FxTexture>,
        output: FxRenderTarget,
        parameters: Map<String, FxParameterValue>,
        fire: Boolean,
    ) {
        val requestedSize = parameters.int("simulationSize")
        ensureSize(requestedSize)
        if (read == null || write == null) error("Heat texture allocation failed")
        val plan = clock.plan(frame.presentationTimeNanos)
        if (plan.reset) clear()
        val cooling = parameters.float("cooling")
        val audioGain = parameters.float("audioGain")
        val onsetActivity = consumeOnsets(frame)
        val onsetFuel = (onsetActivity * audioGain).coerceIn(0f, 1f)
        val energy = (frame.audio?.lowEnergy ?: 0f) * audioGain
        val audio = frame.audio
        val liveActivity = audio?.let {
            maxOf(
                it.rms,
                it.peak * 0.65f,
                it.lowEnergy * 0.25f + it.midEnergy * 0.4f + it.highEnergy * 0.35f,
            ).coerceIn(0f, 1f)
        } ?: 0f
        val buoyancy = if (fire) {
            parameters.float("buoyancy") * (1f + parameters.float("audioLift") * maxOf(liveActivity, onsetActivity))
        } else {
            0.10f
        }
        val seedBits = frame.randomSeed xor (frame.randomSeed ushr 32)
        val seed = (seedBits and 0xffffL).toFloat() / 65535f
        if (!plan.reset) {
            repeat(plan.steps) { step ->
                val currentRead = read ?: error("Heat read texture unavailable")
                val currentWrite = write ?: error("Heat write texture unavailable")
                val burst = if (step == 0) onsetFuel else 0f
                val stepShader = if (fire) FxShaders.FIRE_STEP else FxShaders.HEAT_STEP
                val stepUniforms = if (fire) {
                    mapOf(
                        "uField" to 0,
                        "uFieldSize" to floatArrayOf(size.toFloat(), size.toFloat()),
                        "uDt" to plan.stepSeconds,
                        "uCooling" to cooling,
                        "uEnergy" to energy.coerceIn(0f, 1f),
                        "uBurst" to burst,
                        "uTurbulence" to parameters.float("turbulence"),
                        "uBuoyancy" to buoyancy,
                        "uSeed" to seed,
                        "uTime" to ((frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f),
                        "uSubstep" to step.toFloat(),
                    )
                } else {
                    mapOf(
                        "uField" to 0,
                        "uDt" to plan.stepSeconds,
                        "uCooling" to cooling,
                        "uEnergy" to energy.coerceIn(0f, 1f),
                        "uBurst" to burst,
                        "uTurbulence" to parameters["turbulence"].let { (it as? FxParameterValue.FloatValue)?.value ?: 0.18f },
                        "uBuoyancy" to buoyancy,
                        "uSeed" to seed,
                        "uTime" to ((frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f),
                    )
                }
                passes.draw(stepShader, currentWrite.target(), listOf(currentRead.input()), stepUniforms)
                val oldRead = read
                read = write
                write = oldRead
            }
        }
        val field = read?.input() ?: error("Heat texture unavailable")
        if (fire) {
            passes.draw(FxShaders.FIRE, output, listOf(field), mapOf(
                "uField" to 0,
                "uIntensity" to parameters.float("intensity"),
            ))
        } else {
            val image = inputs["image"] ?: error("heat-ripple requires an input texture")
            passes.draw(FxShaders.HEAT_RIPPLE, output, listOf(image, field), mapOf(
                "uInput" to 0,
                "uField" to 1,
                "uFieldSize" to floatArrayOf(size.toFloat(), size.toFloat()),
                "uOutputSize" to floatArrayOf(output.width.toFloat(), output.height.toFloat()),
                "uRefraction" to parameters.float("refraction"),
                "uTurbulence" to parameters.float("turbulence"),
                "uTime" to ((frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f),
            ))
        }
    }

    fun reset(reason: FxDiscontinuity) {
        clock.reset()
        eventCursor.reset()
        clear()
    }

    override fun close() {
        read?.let(pool::release)
        write?.let(pool::release)
        read = null
        write = null
        size = 0
    }

    private fun ensureSize(next: Int) {
        if (size == next && read != null && write != null) return
        close()
        size = next
        read = pool.acquire(next, next)
        write = pool.acquire(next, next)
        clear()
        clock.reset()
    }

    private fun clear() {
        read?.let { passes.clear(it.target(), 0f, .5f, .5f, 0f) }
        write?.let { passes.clear(it.target(), 0f, .5f, .5f, 0f) }
    }

    private fun consumeOnsets(frame: FxFrameInput): Float {
        var burst = 0f
        frame.audio?.onsetEvents.orEmpty().forEach { event ->
            if (eventCursor.accept(event.id)) {
                val age = frame.presentationTimeNanos - event.timestampNanos
                if (age in 0..250_000_000L) burst = maxOf(burst, event.strength)
            }
        }
        return burst.coerceIn(0f, 1f)
    }
}

private fun Map<String, FxParameterValue>.float(name: String) =
    (get(name) as? FxParameterValue.FloatValue)?.value ?: error("Missing float parameter '$name'")
private fun Map<String, FxParameterValue>.int(name: String) =
    (get(name) as? FxParameterValue.IntValue)?.value ?: error("Missing int parameter '$name'")
private fun Map<String, FxParameterValue>.bool(name: String) =
    (get(name) as? FxParameterValue.BoolValue)?.value ?: error("Missing boolean parameter '$name'")
private fun Map<String, FxParameterValue>.enum(name: String) =
    (get(name) as? FxParameterValue.EnumValue)?.value ?: error("Missing enum parameter '$name'")
private fun Map<String, FxParameterValue>.vector(name: String) =
    (get(name) as? FxParameterValue.VectorValue)?.values ?: error("Missing vector parameter '$name'")
