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

    @Test fun onsetEventsAreConsumedOnceAndTempoFallbackRequiresAudio() {
        val tracker = FxLightningBeatTracker()
        val onset = FxAudioEvent(1L, 1_000_000_000L, .8f)
        fun snapshot(now: Long, phase: Float?, event: FxAudioEvent? = null, rms: Float = .5f) =
            AudioFrameMetadata(now, rms = rms, bpm = 120f, beatPhase = phase, onsetEvents = listOfNotNull(event))
        fun update(now: Long, phase: Float?, event: FxAudioEvent? = null, rms: Float = .5f) =
            tracker.update(now, snapshot(now, phase, event, rms))

        assertNotNull(update(1_014_000_000L, .1f, onset))
        assertNull(update(1_030_000_000L, .12f, onset))
        assertNull(update(1_460_000_000L, .92f))
        assertNull(update(1_510_000_000L, .02f))
        assertNull(update(1_970_000_000L, .95f))
        assertNotNull(update(2_015_000_000L, .03f))
        assertNull(update(2_470_000_000L, .94f, rms = 0f))
        assertNull(update(2_520_000_000L, .04f, rms = 0f))
        assertNull(tracker.update(2_600_000_000L, null))
        tracker.reset()
        assertNull(update(2_900_000_000L, null, onset))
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
