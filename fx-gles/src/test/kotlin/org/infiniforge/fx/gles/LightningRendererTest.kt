package org.infiniforge.fx.gles

import org.infiniforge.fx.api.FxRenderTarget
import org.infiniforge.fx.api.FxTexture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LightningRendererTest {
    @Test fun genericLightningShaderContainsExpectedUniformsAndMath() {
        val shader = FxShaderSource.normalize(FxShaders.LIGHTNING_SEGMENT)
        assertTrue(shader.startsWith("#version 300 es"))
        assertTrue("uniform vec2 uP1;" in shader)
        assertTrue("uniform vec2 uP2;" in shader)
        assertTrue("uniform vec3 uColor;" in shader)
        assertTrue("uniform float uBoltWidth;" in shader)
        assertTrue("uniform float uGlow;" in shader)
        assertTrue("uniform int uBranchCount;" in shader)
        assertTrue("spineDisp" in shader)
        assertTrue("hashSegment" in shader)
        assertTrue("randomSignalSeg" in shader)
    }

    @Test fun slowPhosphorShaderContainsDecayDiffusionAndExcitationBlending() {
        val shader = FxShaderSource.normalize(FxShaders.SLOW_PHOSPHOR)
        assertTrue(shader.startsWith("#version 300 es"))
        assertTrue("uniform sampler2D uPreviousPhosphor;" in shader)
        assertTrue("uniform sampler2D uNewExcitation;" in shader)
        assertTrue("uniform float uDecayRate;" in shader)
        assertTrue("uniform float uBloom;" in shader)
        assertTrue("uniform vec3 uPhosphorColor;" in shader)
        assertTrue("diffused = mix(prev" in shader)
        assertTrue("decayed = diffused * clamp(uDecayRate" in shader)
        assertTrue("combined = max(decayed, excitation)" in shader)
    }

    @Test fun rendererExposesGenericDrawLightningAndSimulateSlowPhosphor() {
        val passes = GlesPassRenderer()
        val renderer = LightningRenderer(passes)
        // Verify class can be instantiated and methods exist with expected signatures
        val drawMethod = renderer::class.java.methods.first { it.name == "drawLightning" }
        assertEquals(12, drawMethod.parameterCount)

        val phosphorMethod = renderer::class.java.methods.first { it.name == "simulateSlowPhosphor" }
        assertEquals(6, phosphorMethod.parameterCount)
    }
}
