package org.infiniforge.fx.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FxLightningStrikeTest {
    @Test fun leaderGrowsThenReturnFrontMovesFromEndToStart() {
        fun frame(age: Float) = FxLightningStrike.sample(age, .34f)
        assertTrue(frame(.01f).leaderEnd in 0f..0.25f)
        assertTrue(frame(.07f).leaderEnd > frame(.01f).leaderEnd)
        assertEquals(0f, frame(.07f).flash)
        assertEquals(1f, frame(.092f).leaderEnd)
        assertTrue(frame(.092f).returnFront > frame(.11f).returnFront)
        assertTrue(frame(.11f).flash > .4f)
        assertEquals(0f, frame(.14f).returnFront)
        assertTrue(frame(.22f).afterglow > frame(.36f).afterglow)
        assertEquals(0f, frame(.5f).leaderEnd)
        assertEquals(0f, frame(-.01f).leaderEnd)
    }

    @Test fun optionalReflashReusesTheChannelAndRestartsTheReturnFront() {
        val single = FxLightningStrike.sample(.224f, .34f)
        val repeated = FxLightningStrike.sample(.224f, .34f, reflash = true)
        assertEquals(single.leaderEnd, repeated.leaderEnd)
        assertTrue(repeated.returnFront > single.returnFront)
        assertTrue(repeated.flash > single.flash)
    }

    @Test fun resultsReflectActualPerLayerDecisionsAndIgnoreTempoPhase() {
        val tracker = FxLightningBeatTracker()
        val decisions = mutableListOf<Pair<Long, FxTriggerResult>>()
        val observer = FxTriggerObserver { node, hit, _, result ->
            assertEquals("foreground", node)
            decisions += hit.id to result
        }
        fun hit(id: Long, ms: Long, strength: Float, confidence: Float = 1f) =
            FxAudioEvent(id, ms * 1_000_000L, strength, FxOnsetFeatures(ms * 1000L, .3f, .8f, listOf(1f), confidence))
        fun select(now: Long, vararg events: FxAudioEvent, phase: Float = .8f): FxAudioEvent? {
            val nanos = now * 1_000_000L
            return tracker.select(nanos, AudioFrameMetadata(nanos, rms = .75f, bpm = 120f, beatPhase = phase,
                onsetEvents = events.toList()), .66f, 65, observer, "foreground")
        }
        val first = hit(1L, 1_000L, .81f)
        assertNull(select(990, first))
        assertTrue(decisions.isEmpty())
        assertEquals(first, select(1_014, first))
        assertNull(select(1_031, first, hit(2L, 1_030L, .8f)))
        assertNull(select(1_095, hit(3L, 1_090L, .21f, .25f)))
        val next = hit(4L, 1_110L, .8f)
        assertEquals(next, select(1_112, next))
        assertNull(select(1_610, hit(5L, 1_450, .9f)))
        assertNull(select(1_980, phase = .92f))
        assertNull(select(2_010, phase = .02f))
        assertEquals(listOf(
            1L to FxTriggerResult.ACCEPTED, 2L to FxTriggerResult.COOLDOWN,
            3L to FxTriggerResult.BELOW_SENSITIVITY, 4L to FxTriggerResult.ACCEPTED, 5L to FxTriggerResult.LATE,
        ), decisions)
        val independent = FxLightningBeatTracker()
        val subtle = hit(6L, 2_050, .35f, .3f)
        val audio = AudioFrameMetadata(2_050_000_000L, onsetEvents = listOf(subtle))
        assertNotNull(independent.select(audio.timestampNanos, audio, .95f, 30, null, "background"))
        assertNull(tracker.select(audio.timestampNanos, audio, .25f, 30, null, "foreground"))
    }

    @Test fun defaultCooldownAllowsTwoFastSeparateAttacks() {
        val tracker = FxLightningBeatTracker()
        val first = FxAudioEvent(1, 1_000_000_000L, .8f)
        val next = FxAudioEvent(2, 1_056_000_000L, .8f)
        for (hit in listOf(first, next)) {
            val now = hit.timestampNanos + 5_000_000L
            assertEquals(hit.timestampNanos, tracker.update(now, AudioFrameMetadata(now, onsetEvents = listOf(hit))))
        }
    }

    @Test fun standaloneAndBeatPresetsAreSourceIndependent() {
        for (name in listOf("lightning-bolt", "lightning-beat")) {
            val preset = BuiltinPresets.all.getValue(name)
            val plan = FxGraphValidator.validate(preset.graph, BuiltinFx.byId)
            assertEquals("generator:$name", plan.orderedNodes.single().effectId)
            assertTrue(preset.graph.connections.isEmpty())
        }
    }
}
