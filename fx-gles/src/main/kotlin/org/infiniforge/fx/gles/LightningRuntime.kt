package org.infiniforge.fx.gles

import org.infiniforge.fx.api.FxAlphaMode
import org.infiniforge.fx.api.FxFrameInput
import org.infiniforge.fx.api.FxLightningBeatTracker
import org.infiniforge.fx.api.FxLightningStrike
import org.infiniforge.fx.api.FxParameterValue
import org.infiniforge.fx.api.FxRenderTarget
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

internal class LightningRuntime(
    private val effectId: String,
    private val passes: GlesPassRenderer,
    private val nodeId: String,
) {
    private val spectrum = effectId == "generator:lightning-spectrum"
    private val beatTracker = FxLightningBeatTracker()
    private var beat: RandomStrike? = null
    private var onsetEpoch = -1L
    private var clockOrigin = -1L
    private val levels = FloatArray(16)
    private val seeds = FloatArray(16)
    private val leaders = FloatArray(16)
    private val returns = FloatArray(16)
    private val flashes = FloatArray(16)
    private val afterglows = FloatArray(16)
    private val palette = FloatArray(levels.size * 3)

    fun render(frame: FxFrameInput, output: FxRenderTarget, parameters: Map<String, FxParameterValue>) {
        val now = frame.presentationTimeNanos
        if (clockOrigin < 0L || now < clockOrigin) {
            reset()
            clockOrigin = now
        }
        val seconds = (now - clockOrigin) / 1_000_000_000.0
        val uniforms = mutableMapOf<String, Any>(
            "uSpectrum" to spectrum,
            "uSize" to floatArrayOf(
                output.width * (output.viewport.right - output.viewport.left),
                output.height * (output.viewport.top - output.viewport.bottom),
            ),
            "uSeed[0]" to seeds,
            "uLeader[0]" to leaders,
            "uReturn[0]" to returns,
            "uFlash[0]" to flashes,
            "uAfterglow[0]" to afterglows,
            "uGlow" to parameters.float("glow"),
        )
        if (spectrum) {
            spectrumFrame(frame, seconds, parameters)
            uniforms["uPalette[0]"] = spectrumPalette(frame.channels.values)
            uniforms["uLevel[0]"] = levels
            uniforms["uMaxHeight"] = parameters.float("maxHeight")
            uniforms["uBarGap"] = parameters.float("barGap")
        } else {
            val afterglow = parameters.float("afterglowSeconds")
            val strike = if (effectId == "generator:lightning-beat") {
                if (onsetEpoch != frame.onsetEpoch) {
                    onsetEpoch = frame.onsetEpoch
                    beatTracker.reset()
                    beat = null
                }
                val hit = beatTracker.select(now, frame.audio, parameters.float("sensitivity"),
                    parameters.int("cooldownMs"), frame.triggerObserver, nodeId)
                if (hit != null) {
                    val rng = Random(frame.randomSeed xor hit.timestampNanos xor nodeId.hashCode().toLong())
                    val startX = .12f + rng.nextFloat() * .76f
                    val startY = .76f + rng.nextFloat() * .20f
                    val endX = .10f + rng.nextFloat() * .80f
                    val endY = .05f + rng.nextFloat() * .34f
                    val intensity = 1f - parameters.float("strengthResponse") * (1f - hit.strength) * .7f
                    val reach = .55f + intensity * .45f
                    beat = RandomStrike(
                        hit.timestampNanos, floatArrayOf(startX, startY),
                        floatArrayOf(startX + (endX - startX) * reach, startY + (endY - startY) * reach),
                        rng.nextFloat() * 511f, intensity,
                    )
                }
                beat ?: return passes.clear(output, a = if (output.alphaMode == FxAlphaMode.OPAQUE) 1f else 0f)
            } else null
            if (strike != null) {
                // Align the bright return stroke with the hit. The standalone bolt
                // keeps the full stepped-leader animation.
                val age = (now - strike.startNanos) / 1_000_000_000f + FxLightningStrike.LEADER_SECONDS
                setFrame(0, age, afterglow, strike.seed)
                flashes[0] *= strike.intensity
                afterglows[0] *= strike.intensity
                uniforms["uStart"] = strike.start
                uniforms["uEnd"] = strike.end
            } else {
                val period = parameters.float("periodSeconds")
                val explicitAge = frame.channels.values[FxLightningStrike.AGE_CHANNEL]
                val cycle = if (explicitAge == null) (seconds / period).toLong() else 0L
                val age = explicitAge ?: (seconds % period).toFloat()
                setFrame(0, age, afterglow, seed(frame.randomSeed xor cycle), parameters.bool("reflash"))
                uniforms["uStart"] = parameters.vector("start").toFloatArray()
                uniforms["uEnd"] = parameters.vector("end").toFloatArray()
            }
            uniforms["uColor"] = parameters.vector("afterglowColor").toFloatArray()
        }
        passes.draw(LightningSpectrumShader.LIGHTNING_SPECTRUM, output, emptyList(), uniforms)
    }

    private fun spectrumPalette(channels: Map<String, Float>): FloatArray {
        val count = (channels["fx.palette.count"]?.toInt() ?: 0).coerceIn(0, 8)
        if (count == 0) return DEFAULT_PALETTE
        for (index in 0 until count) {
            for ((component, key) in "rgb".withIndex()) {
                val srgb = (channels["fx.palette.color.$index.$key"] ?: 0f).coerceIn(0f, 1f)
                palette[index * 3 + component] = srgbToLinear(srgb)
            }
        }
        for (slot in count until levels.size) {
            val first = (slot % count) * 3
            palette.copyInto(palette, slot * 3, first, first + 3)
        }
        return palette
    }

    private fun spectrumFrame(frame: FxFrameInput, seconds: Double, parameters: Map<String, FxParameterValue>) {
        val bands = frame.audio?.bands.orEmpty()
        val bandCount = bands.size.coerceAtMost(16)
        val gain = parameters.float("gain")
        val idle = parameters.float("idleHeight")
        val delta = frame.deltaTimeSeconds.coerceAtMost(.1f)
        for (slot in levels.indices) {
            val signal = if (bands.isEmpty()) {
                idle * (.62f + .38f * sin(seconds * 2.1 + slot * 1.73).toFloat())
            } else {
                val index = slot * bandCount / levels.size
                maxOf(idle, (bands[index] * gain).coerceAtMost(1f))
            }
            val response = if (signal > levels[slot]) .034f else .11f
            levels[slot] += (signal - levels[slot]) * (1f - exp(-delta / response))
            val period = .54 + (slot % 5) * .031
            val clock = seconds + slot * .173
            val cycle = (clock / period).toLong()
            val age = (clock % period).toFloat()
            setFrame(slot, age, .43f, seed(frame.randomSeed xor (cycle * 257 + slot)))
        }
    }

    private fun setFrame(slot: Int, age: Float, duration: Float, seed: Float, reflash: Boolean = false) {
        val sample = FxLightningStrike.sample(age, duration, reflash)
        seeds[slot] = seed
        leaders[slot] = sample.leaderEnd
        returns[slot] = sample.returnFront
        flashes[slot] = sample.flash
        afterglows[slot] = sample.afterglow
    }

    fun reset() {
        beatTracker.reset()
        beat = null
        clockOrigin = -1L
        levels.fill(0f)
    }

    private data class RandomStrike(val startNanos: Long, val start: FloatArray, val end: FloatArray, val seed: Float, val intensity: Float)

    private fun seed(value: Long): Float {
        // Fold nearby cycle/slot IDs into unrelated channel seeds without per-band RNG allocation.
        val mixed = (value xor (value ushr 32)).toInt() * 0x9e3779b9.toInt()
        return ((mixed xor (mixed ushr 16)) and 0xffff) / 128f
    }

    private fun srgbToLinear(value: Float): Float = if (value <= .04045f) value / 12.92f
        else Math.pow((value + .055) / 1.055, 2.4).toFloat()

    private companion object {
        val DEFAULT_PALETTE = FloatArray(48).also { colors ->
            val offsets = doubleArrayOf(0.0, .67, .34)
            for (index in colors.indices) {
                val hue = (index / 3) / 16.0
                colors[index] = (.52 + .48 * cos(2.0 * Math.PI * (hue + offsets[index % 3]))).toFloat()
            }
        }
    }
}
