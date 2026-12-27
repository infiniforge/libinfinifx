package org.infiniforge.fx.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FxCoreTest {
    @Test fun defaultsAndRangesAreChecked() {
        val crt = BuiltinFx.byId.getValue("display:crt")
        assertEquals("shadow_mask", (crt.parameters.first().defaultValue as FxParameterValue.EnumValue).value)
        assertFailsWith<FxGraphValidationException> {
            FxGraphValidator.validate(
                FxGraph("bad", listOf(FxNode("crt", crt.id, mapOf("maskStrength" to FxParameterValue.FloatValue(2f)))),
                    listOf(FxConnection("source", "crt", "image")), "crt"),
                BuiltinFx.byId,
            )
        }
    }

    @Test fun displayDescriptorsAcceptMonochromeColorsAndCrtOrder() {
        val lcd = BuiltinFx.byId.getValue("display:lcd")
        val lcdParameters = FxGraphValidator.validateParameters(lcd, mapOf(
            "mode" to FxParameterValue.EnumValue("grayscale"),
            "grayscaleDarkColor" to FxParameterValue.VectorValue(listOf(.06f, .14f, .06f)),
            "grayscaleTint" to FxParameterValue.VectorValue(listOf(.48f, .64f, .36f)),
        ))
        assertEquals(FxParameterValue.VectorValue(listOf(.06f, .14f, .06f)), lcdParameters.getValue("grayscaleDarkColor"))
        assertEquals(FxParameterValue.VectorValue(listOf(.48f, .64f, .36f)), lcdParameters.getValue("grayscaleTint"))

        val crt = BuiltinFx.byId.getValue("display:crt")
        val crtParameters = FxGraphValidator.validateParameters(crt, mapOf(
            "subpixelOrder" to FxParameterValue.EnumValue("bgr"),
        ))
        assertEquals(FxParameterValue.EnumValue("bgr"), crtParameters.getValue("subpixelOrder"))
    }

    @Test fun acceptsLayeredPresetAndOrdersDependencies() {
        val plan = FxGraphValidator.validate(BuiltinPresets.all.getValue("audio-fire-overlay").graph, BuiltinFx.byId)
        assertEquals(listOf("flame", "over"), plan.orderedNodes.map { it.id })
    }

    @Test fun acceptsSourceFallbackAndRejectsMissingInputsAndCycles() {
        val sourceFallback = FxGraph("source-fallback", listOf(FxNode("water", "distort:water-refraction")), emptyList(), "water")
        assertEquals("water", FxGraphValidator.validate(sourceFallback, BuiltinFx.byId).orderedNodes.single().id)

        val missing = FxGraph("missing", listOf(FxNode("blend", "composite:blend")), emptyList(), "blend")
        assertTrue(assertFailsWith<FxGraphValidationException> {
            FxGraphValidator.validate(missing, BuiltinFx.byId)
        }.diagnostics.any { it.code == "missing-input" })

        val cycle = FxGraph(
            "cycle", listOf(FxNode("a", "display:crt"), FxNode("b", "display:lcd")),
            listOf(FxConnection("b", "a", "image"), FxConnection("a", "b", "image")), "b",
        )
        assertTrue(assertFailsWith<FxGraphValidationException> {
            FxGraphValidator.validate(cycle, BuiltinFx.byId)
        }.diagnostics.any { it.code == "cycle" })
    }

    @Test fun eventCursorDeduplicatesReusedSnapshotsAndResets() {
        val cursor = FxEventCursor()
        assertTrue(cursor.accept(10))
        assertTrue(!cursor.accept(10))
        assertTrue(!cursor.accept(9))
        assertTrue(cursor.accept(11))
        cursor.reset()
        assertTrue(cursor.accept(1))
    }

    @Test fun metadataSanitizesInvalidFloatsAndBoundsBands() {
        val meta = AudioFrameMetadata(3, rms = Float.NaN, peak = 5f, bands = listOf(Float.NEGATIVE_INFINITY, .5f), bpm = 800f, beatPhase = -.25f)
        assertEquals(0f, meta.rms)
        assertEquals(1f, meta.peak)
        assertEquals(listOf(0f, .5f), meta.bands)
        assertEquals(null, meta.bpm)
        assertEquals(.75f, meta.beatPhase)
    }

    @Test fun rotozoomAndKaleidoscopePresetsAreRegisteredAndValidate() {
        for (presetName in listOf("album-art-rotozoom", "kaleidoscope")) {
            val preset = BuiltinPresets.all.getValue(presetName)
            val plan = FxGraphValidator.validate(preset.graph, BuiltinFx.byId)
            assertEquals(1, plan.orderedNodes.size)
            assertEquals(presetName, preset.name)
        }
        assertTrue("distort:rotozoom" in BuiltinFx.byId)
        assertTrue("distort:kaleidoscope" in BuiltinFx.byId)
    }

    @Test fun hueShiftAcceptsGeneratorInputAndValidatesItsAngle() {
        val hueShift = BuiltinFx.byId.getValue("color:hue-shift")
        val defaults = FxGraphValidator.validateParameters(hueShift, emptyMap())
        assertEquals(FxParameterValue.IntValue(0), defaults.getValue("degrees"))
        assertEquals(FxParameterValue.BoolValue(false), defaults.getValue("autoRotate"))
        assertEquals(FxParameterValue.IntValue(60), defaults.getValue("rotationSpeed"))
        assertFailsWith<FxGraphValidationException> {
            FxGraphValidator.validateParameters(hueShift, mapOf("degrees" to FxParameterValue.IntValue(181)))
        }
        val graph = FxGraph(
            "recolored-bolt",
            listOf(FxNode("bolt", "generator:lightning-bolt"),
                FxNode("hue", hueShift.id, mapOf(
                    "degrees" to FxParameterValue.IntValue(-120),
                    "autoRotate" to FxParameterValue.BoolValue(true),
                    "rotationSpeed" to FxParameterValue.IntValue(-180),
                ))),
            listOf(FxConnection("bolt", "hue", "image")),
            "hue",
        )
        assertEquals(listOf("bolt", "hue"), FxGraphValidator.validate(graph, BuiltinFx.byId).orderedNodes.map { it.id })
    }

    @Test fun fixedStepPlanBoundsCatchupAndResetsOnLongGaps() {
        val clock = FxFixedStepClock(stepSeconds = .01f, maxSteps = 3)
        assertEquals(0, clock.plan(0).steps)
        assertEquals(3, clock.plan(100_000_000).steps)
        assertTrue(clock.plan(1_000_000_000).reset)
        assertTrue(clock.plan(1_000_000_000).reset)
    }
}
