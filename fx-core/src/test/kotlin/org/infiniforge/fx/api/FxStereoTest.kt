package org.infiniforge.fx.api

import kotlin.math.*
import kotlin.test.*

class FxStereoTest {
    @Test fun packedImagesUseOrientedCroppedDimensionsAndRejectIncompletePairs() {
        assertEquals(320 to 180, FxStereoInput.SideBySide(FxTexture(1,640,180)).eyeSize())
        assertEquals(320 to 180, FxStereoInput.SideBySide(FxTexture(1,180,640,orientationDegrees=90)).eyeSize())
        assertEquals(160 to 180, FxStereoInput.SideBySide(FxTexture(1,640,180,uvRect=FxRect(.25f,0f,.75f,1f))).eyeSize())
        assertFailsWith<IllegalArgumentException> { FxStereoInput.SideBySide(FxTexture(1,641,180)) }
        assertFailsWith<IllegalArgumentException> { FxStereoInput.Separate(FxTexture(1,320,180),FxTexture(2,180,320)) }
        assertEquals(320 to 180, FxStereoInput.Separate(FxTexture(1,320,180),FxTexture(2,640,360)).eyeSize())
    }
    @Test fun lensInverseRoundTripsBothOffCenterEyes() {
        for (lens in listOf(FxStereoLens(),FxStereoLens(.8f,.2f,.4f,.55f,.9f),FxStereoLens(4f,4f,.1f,.9f,.25f))) {
            for (x in listOf(0f,.25f,.5f,.75f,1f)) for (y in listOf(0f,.5f,1f)) {
                val warped=lens.distort(x,y);val restored=lens.undistort(warped.first,warped.second)
                assertEquals(x,restored.first,.0001f);assertEquals(y,restored.second,.0001f)
            }
        }
    }
    @Test fun depthAndMotionInputsAreBounded() {
        assertEquals(256 to 144,FxStereoDepthOptions().size(3840,2160))
        assertEquals(16 to 8,FxStereoDepthOptions().size(16,8))
        assertEquals(1 to 256,FxStereoDepthOptions().size(1,10000))
        assertFailsWith<IllegalArgumentException> { FxStereoDepthOptions(1024) }
        assertFailsWith<IllegalArgumentException> { FxStereoDepthOptions(searchRadiusPixels=33) }
        assertFailsWith<IllegalArgumentException> { FxStereoOptions(viewPosition=Float.NaN) }
        assertFailsWith<IllegalArgumentException> { FxStereoLens(k1=-1f) }
        assertFailsWith<IllegalArgumentException> { FxStereoInput.Anaglyph(FxTexture(1,1,1),contentVersion=-1) }
    }
    @Test fun tiltRecenterClampingAndDisplayRotationAreStable() {
        val c=FxStereoTiltController(smoothingSeconds=0f)
        assertEquals(.5f,c.updateAcceleration(0f,9.81f,0f,1))
        assertEquals(1f,c.updateAcceleration(9.81f,0f,0f,2))
        c.recenter();assertEquals(.5f,c.viewPosition)
        assertEquals(0f,c.updateAcceleration(0f,9.81f,0f,3))
        assertEquals(.5f,c.updateAcceleration(9.81f,0f,0f,4,90))
        assertEquals(1f,c.updateAcceleration(0f,9.81f,0f,5,90))
        c.reset();assertEquals(.5f,c.updateAcceleration(0f,0f,9.81f,6))
    }
    @Test fun invalidOrStaleSensorEventsCannotMoveTheViewpoint() {
        val c=FxStereoTiltController(smoothingSeconds=0f)
        c.updateAcceleration(0f,9.81f,0f,10)
        c.updateAcceleration(2f,9f,0f,11)
        val before=c.viewPosition
        assertEquals(before,c.updateAcceleration(Float.NaN,9f,0f,12))
        assertEquals(before,c.updateAcceleration(0f,0f,0f,13))
        assertEquals(before,c.updateAcceleration(-9f,0f,0f,10))
        assertEquals(before,c.updateAcceleration(-9f,0f,0f,11))
    }
    @Test fun filteringUsesElapsedTimeRatherThanSensorFrameCount() {
        fun position(steps:Int):Float {
            val c=FxStereoTiltController()
            c.updateAcceleration(0f,9.81f,0f,0)
            for (i in 1..steps) c.updateAcceleration(1f,9.7f,0f,i*100_000_000L/steps)
            return c.viewPosition
        }
        assertEquals(position(1),position(20),.0001f)
    }
}
