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

/** Presentation-clock trigger policy for one beat-lightning layer. */
class FxLightningBeatTracker {
    private val cursor = FxEventCursor()
    private var lastStrike = -1L

    fun update(nowNanos: Long, audio: AudioFrameMetadata?): Long? =
        select(nowNanos, audio, .66f, 52, null, "")?.timestampNanos

    fun select(
        nowNanos: Long,
        audio: AudioFrameMetadata?,
        sensitivity: Float,
        cooldownMs: Int,
        observer: FxTriggerObserver?,
        nodeId: String,
    ): FxAudioEvent? {
        var accepted: FxAudioEvent? = null
        val minimum = .81f - sensitivity * .68f
        for (event in audio?.onsetEvents.orEmpty()) {
            if (event.timestampNanos > nowNanos) break
            if (!cursor.accept(event.id)) continue
            val confidence = event.onset?.confidence ?: 1f
            val salience = .62f * event.strength + .38f * confidence
            val result = when {
                nowNanos - event.timestampNanos > 120_000_000L -> FxTriggerResult.LATE
                salience < minimum -> FxTriggerResult.BELOW_SENSITIVITY
                lastStrike >= 0 && event.timestampNanos - lastStrike < cooldownMs * 1_000_000L -> FxTriggerResult.COOLDOWN
                accepted != null -> FxTriggerResult.FRAME_COLLISION
                else -> FxTriggerResult.ACCEPTED
            }
            if (result == FxTriggerResult.ACCEPTED) {
                lastStrike = event.timestampNanos
                accepted = event
            }
            observer?.decision(nodeId, event, nowNanos, result)
        }
        return accepted
    }

    fun reset() {
        cursor.reset()
        lastStrike = -1L
    }
}
