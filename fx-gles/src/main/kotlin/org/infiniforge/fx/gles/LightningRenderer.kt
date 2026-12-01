package org.infiniforge.fx.gles

import org.infiniforge.fx.api.FxRenderTarget
import org.infiniforge.fx.api.FxTexture

/**
 * Generic procedural lightning and slow-phosphor persistence renderer for libinfiniFX.
 *
 * Provides generic arbitrary-point lightning drawing from (x1, y1) to (x2, y2),
 * and slow-phosphor simulation to produce decaying luminous afterimages.
 */
class LightningRenderer internal constructor(
    private val passes: GlesPassRenderer,
) {
    /**
     * Draws a generic procedural lightning bolt from (x1, y1) to (x2, y2).
     *
     * @param target Output GLES render target.
     * @param x1 Start X coordinate in normalized [0, 1] screen coordinates.
     * @param y1 Start Y coordinate in normalized [0, 1] screen coordinates.
     * @param x2 End X coordinate in normalized [0, 1] screen coordinates.
     * @param y2 End Y coordinate in normalized [0, 1] screen coordinates.
     * @param color Base RGB color of the lightning bolt.
     * @param width Line width multiplier.
     * @param glow Outer corona / bloom multiplier.
     * @param branchCount Number of procedural side tendrils (0 to 8).
     * @param seed Random seed for path generation.
     * @param time Animation time in seconds.
     * @param intensity Brightness / current intensity multiplier.
     */
    fun drawLightning(
        target: FxRenderTarget,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        color: FloatArray = floatArrayOf(0.9f, 0.95f, 1f),
        width: Float = 1f,
        glow: Float = 1f,
        branchCount: Int = 5,
        seed: Float = 0f,
        time: Float = 0f,
        intensity: Float = 1f,
    ) {
        passes.drawLightning(
            target = target,
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            color = color,
            width = width,
            glow = glow,
            branchCount = branchCount,
            seed = seed,
            time = time,
            intensity = intensity,
        )
    }

    /**
     * Simulates slow phosphors with persistence and afterglow decay.
     *
     * @param previousPhosphor Persistent texture containing the previous frame's phosphor excitation.
     * @param newExcitation Newly drawn excitation (e.g. lightning) in the current frame, or null for decay only.
     * @param output Destination render target for the decayed/combined phosphor state.
     * @param decayRate Decay factor per frame (typically 0.85 to 0.96 for slow phosphors like P7).
     * @param bloom Spatial phosphor lattice diffusion / halo factor.
     * @param phosphorColor Relaxation afterglow tint.
     */
    fun simulateSlowPhosphor(
        previousPhosphor: FxTexture,
        newExcitation: FxTexture?,
        output: FxRenderTarget,
        decayRate: Float = 0.92f,
        bloom: Float = 0.15f,
        phosphorColor: FloatArray = floatArrayOf(0.2f, 0.95f, 0.6f),
    ) {
        passes.simulateSlowPhosphor(
            previousPhosphor = previousPhosphor,
            newExcitation = newExcitation,
            output = output,
            decayRate = decayRate,
            bloom = bloom,
            phosphorColor = phosphorColor,
        )
    }
}
