package org.infiniforge.fx.gles

import org.infiniforge.fx.api.FxDiscontinuity
import org.infiniforge.fx.api.FxFixedStepClock
import org.infiniforge.fx.api.FxFrameInput
import org.infiniforge.fx.api.FxParameterValue
import org.infiniforge.fx.api.FxRenderTarget
import org.infiniforge.fx.api.FxTexture
import kotlin.math.max

/**
 * Stateful slow-phosphor persistence simulation for lightning and electric discharge effects.
 *
 * Simulates high-voltage lightning strikes onto a CRT/oscilloscope slow-phosphor layer.
 * Each strike flash excites the phosphor, leaving a luminous, softly diffused afterimage
 * that decays naturally over subsequent frames.
 */
internal class PhosphorLightningSimulation(
    private val passes: GlesPassRenderer,
    private val pool: SurfacePool,
) : AutoCloseable {
    private var width = 0
    private var height = 0
    private var readPhosphor: FxSurface? = null
    private var writePhosphor: FxSurface? = null
    private var lightningScratch: FxSurface? = null
    private val clock = FxFixedStepClock(stepSeconds = 1f / 60f, maxSteps = 4, discontinuitySeconds = 0.5f)
    private var lastTimeNanos = 0L

    fun render(
        frame: FxFrameInput,
        inputs: Map<String, FxTexture>,
        output: FxRenderTarget,
        parameters: Map<String, FxParameterValue>,
    ) {
        val targetWidth = max(output.width, 1)
        val targetHeight = max(output.height, 1)

        val surfacesOk = try {
            ensureSize(targetWidth, targetHeight)
            readPhosphor != null && writePhosphor != null && lightningScratch != null
        } catch (_: Throwable) {
            false
        }

        val bands = frame.audio?.bands.orEmpty()
        fun bandGroup(start: Int) = FloatArray(4) { index -> bands.getOrNull(start + index) ?: 0f }
        val hasBands = bands.isNotEmpty()
        val time = (frame.presentationTimeNanos % 600_000_000_000L) / 1_000_000_000f
        val seedBits = frame.randomSeed xor (frame.randomSeed ushr 32)
        val seed = (seedBits and 0xffffL).toFloat() / 65535f

        val lightningUniforms = mapOf(
            "uBands0" to bandGroup(0),
            "uBands1" to bandGroup(4),
            "uBands2" to bandGroup(8),
            "uBands3" to bandGroup(12),
            "uBandCount" to minOf(16, bands.size),
            "uAudioPresent" to if (hasBands) 1 else 0,
            "uTime" to time,
            "uSeed" to seed,
            "uGain" to ((parameters["gain"] as? FxParameterValue.FloatValue)?.value ?: 1f),
            "uMaxHeight" to ((parameters["maxHeight"] as? FxParameterValue.FloatValue)?.value ?: 1f),
            "uWidthScale" to ((parameters["widthScale"] as? FxParameterValue.FloatValue)?.value ?: 1f),
            "uGlow" to ((parameters["glow"] as? FxParameterValue.FloatValue)?.value ?: 0.9f),
            "uIdleHeight" to ((parameters["idleHeight"] as? FxParameterValue.FloatValue)?.value ?: 0.14f),
            "uAnimationSpeed" to ((parameters["animationSpeed"] as? FxParameterValue.FloatValue)?.value ?: 20f),
            "uBranchCount" to ((parameters["branchCount"] as? FxParameterValue.IntValue)?.value ?: 6),
            "uPaletteCount" to (frame.channels.values["fx.palette.count"]?.toInt()?.coerceIn(1, 8) ?: 1),
            "uPalette0" to framePalette(frame.channels.values, 0),
            "uPalette1" to framePalette(frame.channels.values, 1),
            "uPalette2" to framePalette(frame.channels.values, 2),
            "uPalette3" to framePalette(frame.channels.values, 3),
            "uPalette4" to framePalette(frame.channels.values, 4),
            "uPalette5" to framePalette(frame.channels.values, 5),
            "uPalette6" to framePalette(frame.channels.values, 6),
            "uPalette7" to framePalette(frame.channels.values, 7),
            "uOutputAlphaMode" to 2, // Premultiplied
            "uOutputColorEncoding" to 0, // Linear
        )

        if (!surfacesOk) {
            // Direct draw fallback without persistent phosphor buffer
            passes.draw(LightningSpectrumShader.LIGHTNING_SPECTRUM, output, emptyList(), lightningUniforms)
            return
        }

        val plan = clock.plan(frame.presentationTimeNanos)
        if (plan.reset) clear()

        val dt = if (lastTimeNanos > 0L) {
            ((frame.presentationTimeNanos - lastTimeNanos) / 1_000_000_000.0).coerceIn(0.001, 0.1)
        } else {
            1.0 / 60.0
        }
        lastTimeNanos = frame.presentationTimeNanos

        // Exponential phosphor decay factor (frame-rate independent)
        val decayRate = Math.pow(0.88, dt * 60.0).toFloat().coerceIn(0.70f, 0.98f)

        val scratch = lightningScratch!!
        val read = readPhosphor!!
        val write = writePhosphor!!

        // Clear current frame's lightning scratch surface
        passes.clear(scratch.target(), 0f, 0f, 0f, 0f)

        // Draw primary procedural frequency lightning into scratch surface
        passes.draw(LightningSpectrumShader.LIGHTNING_SPECTRUM, scratch.target(), emptyList(), lightningUniforms)

        // Draw stochastic cross-band discharge arcs between active peaks on dynamic transients
        if (hasBands && bands.size >= 4) {
            val highEnergy = frame.audio?.highEnergy ?: 0f
            val midEnergy = frame.audio?.midEnergy ?: 0f
            if (highEnergy > 0.35f || midEnergy > 0.45f) {
                val p1Index = (seed * 11.0f).toInt() % minOf(16, bands.size)
                val p2Index = ((seed * 17.0f).toInt() + 3) % minOf(16, bands.size)
                val h1 = (bands[p1Index] * 0.8f).coerceIn(0.1f, 0.9f)
                val h2 = (bands[p2Index] * 0.8f).coerceIn(0.1f, 0.9f)
                val x1 = (p1Index + 0.5f) / 16f
                val x2 = (p2Index + 0.5f) / 16f
                passes.drawLightning(
                    target = scratch.target(),
                    x1 = x1,
                    y1 = h1,
                    x2 = x2,
                    y2 = h2,
                    color = framePalette(frame.channels.values, p1Index % 8),
                    width = 0.85f,
                    glow = 1.2f,
                    branchCount = 3,
                    seed = seed + 0.5f,
                    time = time,
                    intensity = (highEnergy * 1.2f).coerceIn(0.3f, 1f),
                )
            }
        }

        // Simulate slow phosphor afterglow: combine persistent decayed phosphor with new excitation
        val primaryPalette = framePalette(frame.channels.values, 0)
        passes.simulateSlowPhosphor(
            previousPhosphor = read.input(),
            newExcitation = scratch.input(),
            output = write.target(),
            decayRate = decayRate,
            bloom = 0.12f,
            phosphorColor = primaryPalette,
        )

        // Swap ping-pong surfaces: write becomes next frame's persistent read
        readPhosphor = write
        writePhosphor = read

        // Composite persistent phosphor afterimage layer onto final output target
        passes.draw(
            fragmentSource = FxShaders.COPY,
            target = output,
            textures = listOf(readPhosphor!!.input()),
            uniforms = mapOf("uInput" to 0),
        )
    }

    fun reset(reason: FxDiscontinuity) {
        clock.reset()
        lastTimeNanos = 0L
        clear()
    }

    override fun close() {
        readPhosphor?.let(pool::release)
        writePhosphor?.let(pool::release)
        lightningScratch?.let(pool::release)
        readPhosphor = null
        writePhosphor = null
        lightningScratch = null
        width = 0
        height = 0
        lastTimeNanos = 0L
    }

    private fun ensureSize(nextW: Int, nextH: Int) {
        if (width == nextW && height == nextH && readPhosphor != null && writePhosphor != null && lightningScratch != null) return
        close()
        width = nextW
        height = nextH
        readPhosphor = pool.acquire(nextW, nextH)
        writePhosphor = pool.acquire(nextW, nextH)
        lightningScratch = pool.acquire(nextW, nextH)
        clear()
        clock.reset()
    }

    private fun clear() {
        readPhosphor?.let { passes.clear(it.target(), 0f, 0f, 0f, 0f) }
        writePhosphor?.let { passes.clear(it.target(), 0f, 0f, 0f, 0f) }
        lightningScratch?.let { passes.clear(it.target(), 0f, 0f, 0f, 0f) }
    }

    private fun framePalette(channels: Map<String, Float>, index: Int): FloatArray {
        val prefix = "fx.palette.color.$index."
        return floatArrayOf(
            channels[prefix + "r"] ?: 0.18f,
            channels[prefix + "g"] ?: 0.72f,
            channels[prefix + "b"] ?: 1f,
        )
    }
}
