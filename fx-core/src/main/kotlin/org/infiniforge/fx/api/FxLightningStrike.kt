package org.infiniforge.fx.api

import kotlin.math.exp

/** Samples a slowed-down lightning strike for a renderer. Progress follows the channel from start (0) to end (1). */
object FxLightningStrike {
    const val AGE_CHANNEL = "fx.lightning.ageSeconds"
    const val LEADER_SECONDS = .084f
    const val RETURN_SECONDS = .032f
    private const val REFLASH_DELAY = .128f

    data class Frame(
        val leaderEnd: Float,
        val returnFront: Float,
        val flash: Float,
        val afterglow: Float,
    )

    /** Negative ages and ages beyond the afterglow return an empty frame. */
    fun sample(ageSeconds: Float, afterglowSeconds: Float, reflash: Boolean = false): Frame {
        require(ageSeconds.isFinite())
        require(afterglowSeconds.isFinite() && afterglowSeconds > 0f)
        if (ageSeconds < 0f) return EMPTY
        if (ageSeconds < LEADER_SECONDS) {
            // The leader advances in discrete steps, with time to see the first segment.
            val step = (ageSeconds / LEADER_SECONDS * 7f).toInt()
            return Frame((step + 1) / 8f, 1f, 0f, 0f)
        }
        val elapsed = ageSeconds - LEADER_SECONDS
        val secondStroke = reflash && elapsed >= REFLASH_DELAY
        val strokeAge = if (secondStroke) elapsed - REFLASH_DELAY else elapsed
        val returnFront = (1f - strokeAge / RETURN_SECONDS).coerceIn(0f, 1f)
        val flash = (if (secondStroke) .64f else 1f) * exp(-strokeAge * 24f)
        val fade = (1f - strokeAge / afterglowSeconds).coerceIn(0f, 1f)
        val remainingGlow = if (secondStroke) {
            (1f - elapsed / afterglowSeconds).coerceIn(0f, 1f)
        } else 0f
        if (fade == 0f) return EMPTY
        return Frame(1f, returnFront, flash * fade, maxOf(remainingGlow, fade * fade * if (secondStroke) .66f else 1f))
    }

    private val EMPTY = Frame(0f, 1f, 0f, 0f)
}

/** Per-node trigger for timestamped transients, with estimated tempo phase as a fallback. */
class FxLightningBeatTracker {
    private val cursor = FxEventCursor()
    private var lastStrike = -1L
    private var lastOnset = -1L
    private var previousPhase: Float? = null

    /** Returns the strike start timestamp when a new channel should be generated. */
    fun update(nowNanos: Long, audio: AudioFrameMetadata?): Long? {
        val previous = previousPhase
        val phase = audio?.beatPhase
        previousPhase = phase
        if (audio == null) return null

        val onset = audio.onsetEvents.filter { nowNanos - it.timestampNanos in 0L..120_000_000L }
            .maxByOrNull { it.id }
            ?.takeIf { cursor.accept(it.id) }
        if (onset != null) lastOnset = onset.timestampNanos
        if (lastStrike >= 0L && nowNanos - lastStrike < 165_000_000L) return null

        // Prefer measured transients while they are arriving at the estimated tempo.
        val tempo = audio.bpm
        val tempoBeat = previous != null && phase != null && previous - phase > .5f && tempo != null &&
            (lastOnset < 0L || nowNanos - lastOnset > 90_000_000_000.0 / tempo) &&
            maxOf(audio.rms, audio.lowEnergy, audio.peak) > .015f
        if (onset == null && !tempoBeat) return null
        lastStrike = nowNanos
        return nowNanos
    }

    fun reset() {
        cursor.reset()
        lastStrike = -1L
        lastOnset = -1L
        previousPhase = null
    }
}
