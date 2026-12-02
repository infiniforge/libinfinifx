package org.infiniforge.fx.api

import kotlin.test.*

class FxStereoDetectionTest {
    @Test fun virtualBoyUsesActualCorePackingAndPalette() {
        val hints=FxStereoHints(platform=FxStereoPlatform.VIRTUAL_BOY,coreOptions=mapOf("vb_3dmode" to "anaglyph","vb_anaglyph_preset" to "red & blue"))
        val found=FxStereoDetector.detect(hints)
        assertEquals(FxStereoDetectionStatus.CONFIRMED,found.status)
        assertEquals(FxAnaglyph.RED_BLUE,found.glasses)
        assertIs<FxStereoInput.Anaglyph>(found.bind(FxTexture(1,384,224)))
        assertEquals(FxStereoDetectionStatus.UNKNOWN,FxStereoDetector.detect(hints.copy(coreOptions=mapOf("vb_3dmode" to "anaglyph"))).status)
        assertEquals(FxStereoDetectionStatus.UNSUPPORTED,FxStereoDetector.detect(hints.copy(coreOptions=mapOf("vb_3dmode" to "vli"))).status)
    }
    @Test fun dualScreensAndNativeStereoEyesAreDistinct() {
        val hints=FxStereoHints(platform=FxStereoPlatform.NINTENDO_3DS)
        assertEquals(FxStereoPacking.UNKNOWN,FxStereoDetector.detect(hints).packing)
        val packed=FxStereoDetector.detect(hints.copy(coreOptions=mapOf("citra_render_3d" to "side_by_side")))
        assertTrue(packed.requiresEyeRegions)
        assertNull(packed.bind(FxTexture(1,800,480)))
        val top=FxStereoDetector.detect(hints.copy(coreOptions=mapOf("citra_render_3d" to "side_by_side"),imageRegion=FxRect(0f,.5f,1f,1f)))
        assertEquals(400 to 240,top.bind(FxTexture(1,800,480))!!.eyeSize())
        assertEquals(FxStereoPacking.SEPARATE,FxStereoDetector.detect(hints.copy(separateEyeTextures=true)).packing)
        assertEquals(FxStereoPacking.MONO,FxStereoDetector.detect(hints.copy(stereoEnabled=false,separateEyeTextures=true)).packing)
    }
    @Test fun platformNamesDoNotTurnOrdinaryGamesIntoStereo() {
        for (platform in FxStereoPlatform.entries) assertEquals(FxStereoDetectionStatus.UNKNOWN,FxStereoDetector.detect(FxStereoHints(platform)).status)
        for (platform in listOf(FxStereoPlatform.NES,FxStereoPlatform.MASTER_SYSTEM)) {
            assertEquals(FxStereoPacking.FRAME_SEQUENTIAL,FxStereoDetector.detect(FxStereoHints(platform,shutterEye=FxStereoEye.RIGHT)).packing)
            assertEquals(FxStereoPacking.ANAGLYPH,FxStereoDetector.detect(FxStereoHints(platform,packing=FxStereoPacking.ANAGLYPH,glasses=FxAnaglyph.RED_BLUE)).packing)
        }
    }
    @Test fun paddedFramesRequireActualEyeCropsAndMonoIgnoresStereoRegions() {
        val hints=FxStereoHints(platform=FxStereoPlatform.VIRTUAL_BOY,coreOptions=mapOf("vb_3dmode" to "side-by-side","vb_sidebyside_separation" to "8"),imageRegion=FxRect(0f,0f,1f,1f))
        assertTrue(FxStereoDetector.detect(hints).requiresEyeRegions)
        val cropHints=hints.copy(leftEyeRegion=FxRect(0f,0f,.45f,1f),rightEyeRegion=FxRect(.55f,0f,1f,1f))
        assertFalse(FxStereoDetector.detect(cropHints).requiresEyeRegions)
        assertIs<FxStereoInput.Separate>(FxStereoDetector.detect(cropHints).bind(FxTexture(1,800,240)))
        val mono=FxStereoDetector.detect(cropHints.copy(stereoEnabled=false)).bind(FxTexture(1,800,240)) as FxStereoInput.Separate
        assertEquals(mono.left,mono.right)
        assertFailsWith<IllegalArgumentException> { FxStereoHints(leftEyeRegion=FxRect(0f,0f,.5f,1f)) }
        assertEquals(FxStereoDetectionStatus.UNSUPPORTED,FxStereoDetector.detect(hints.copy(coreOptions=mapOf("vb_3dmode" to "cyberscope"))).status)
    }
    @Test fun framePairingUsesEyeSignalAndCannotMixDroppedDuplicatedOrStaleFrames() {
        val p=FxStereoFramePairer<String>()
        assertNull(p.accept(0,FxStereoEye.RIGHT,"R0"))
        assertNull(p.accept(0,FxStereoEye.LEFT,"stale"))
        assertNull(p.accept(1,FxStereoEye.LEFT,"duplicate",duplicate=true))
        assertNull(p.accept(2,FxStereoEye.LEFT,"L2")) // gap discards R0
        assertNull(p.accept(3,FxStereoEye.LEFT,"L3")) // repeated phase replaces pending L2
        val pair=p.accept(4,FxStereoEye.RIGHT,"R4")!!
        assertEquals("L3",pair.left);assertEquals("R4",pair.right)
        assertNull(p.accept(5,null,"unknown"))
        assertNull(p.accept(6,FxStereoEye.LEFT,"L6"))
        val next=p.accept(7,FxStereoEye.RIGHT,"R7")!!
        assertEquals("L6",next.left)
        p.reset()
        assertNull(p.accept(0,FxStereoEye.RIGHT,"R"))
        assertEquals("R",p.accept(1,FxStereoEye.LEFT,"L")!!.right)
    }
}
