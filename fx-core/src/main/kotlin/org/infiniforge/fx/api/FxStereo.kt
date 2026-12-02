package org.infiniforge.fx.api

import kotlin.math.*

/** The physical order of the two views in an oriented, double-wide image. */
enum class FxStereoOrder { PARALLEL, CROSS_EYE }
enum class FxStereoMode { FLAT_LEFT, FLAT_RIGHT, ANAGLYPH, PARALLEL, CROSS_EYE, CARDBOARD, VIEWPOINT }
enum class FxAnaglyph { RED_CYAN, RED_BLUE, RED_GREEN, GREEN_MAGENTA, AMBER_BLUE }

/** Normalized eye-space radial sampling map, not a Cardboard QR/device-parameter decoder. */
data class FxStereoLens(
    val k1: Float = 0f, val k2: Float = 0f,
    val centerX: Float = .5f, val centerY: Float = .5f, val scale: Float = 1f,
) {
    init {
        require(k1.isFinite() && k1 in 0f..4f && k2.isFinite() && k2 in 0f..4f)
        require(centerX.isFinite() && centerX in 0f..1f && centerY.isFinite() && centerY in 0f..1f)
        require(scale.isFinite() && scale in .25f..4f)
    }
    fun distort(x: Float, y: Float): Pair<Float, Float> {
        require(x.isFinite() && y.isFinite())
        val dx = x - centerX; val dy = y - centerY; val r2 = dx * dx + dy * dy
        val factor = scale * (1f + k1 * r2 + k2 * r2 * r2)
        return centerX + dx * factor to centerY + dy * factor
    }
    fun undistort(x: Float, y: Float): Pair<Float, Float> {
        require(x.isFinite() && y.isFinite())
        val dx = x - centerX; val dy = y - centerY; val radius = hypot(dx, dy)
        if (radius == 0f) return x to y
        var low = 0f; var high = radius / scale
        repeat(24) {
            val r = (low + high) * .5f; val r2 = r * r
            if (r * scale * (1f + k1 * r2 + k2 * r2 * r2) < radius) low = r else high = r
        }
        val factor = (low + high) * .5f / radius
        return centerX + dx * factor to centerY + dy * factor
    }
}
data class FxStereoLensProfile(val left: FxStereoLens = FxStereoLens(), val right: FxStereoLens = FxStereoLens())

/** Host-owned decoded textures. Increment contentVersion whenever their pixels change in place. */
sealed interface FxStereoInput {
    val contentVersion: Long
    data class Separate(val left: FxTexture, val right: FxTexture, override val contentVersion: Long = 0L) : FxStereoInput {
        init { require(contentVersion >= 0); eyeSize() }
    }
    data class SideBySide(
        val image: FxTexture, val order: FxStereoOrder = FxStereoOrder.PARALLEL,
        /** Supply only for already lens-warped input; plain Cardboard-order pairs need no profile. */
        val lensProfile: FxStereoLensProfile? = null,
        override val contentVersion: Long = 0L,
    ) : FxStereoInput { init { require(contentVersion >= 0); eyeSize() } }
    data class Anaglyph(
        val image: FxTexture, val glasses: FxAnaglyph = FxAnaglyph.RED_CYAN,
        override val contentVersion: Long = 0L,
    ) : FxStereoInput { init { require(contentVersion >= 0) } }

    fun textures(): List<FxTexture> = when (this) {
        is Separate -> listOf(left, right)
        is SideBySide -> listOf(image)
        is Anaglyph -> listOf(image)
    }
    /** Logical size after crop/orientation, before packing. Separate eyes must have matching aspect. */
    fun eyeSize(): Pair<Int, Int> = when (this) {
        is Separate -> left.orientedSize().also { (w, h) ->
            val (rw, rh) = right.orientedSize()
            require(abs(w.toDouble() / h - rw.toDouble() / rh) <= .001 * w / h) {
                "Separate stereo eyes must have matching cropped/oriented aspect ratios"
            }
        }
        is SideBySide -> image.orientedSize().let { (w, h) ->
            require(w >= 2 && w % 2 == 0) { "Double-wide input must have an even oriented width" }
            w / 2 to h
        }
        is Anaglyph -> image.orientedSize()
    }
}
private fun FxTexture.orientedSize(): Pair<Int, Int> {
    val w = (width * (uvRect.right - uvRect.left)).roundToInt().coerceAtLeast(1)
    val h = (height * (uvRect.top - uvRect.bottom)).roundToInt().coerceAtLeast(1)
    return if (orientationDegrees % 180 == 0) w to h else h to w
}

/** Bounded, cached rectified-image correspondence; these are estimation pixels, not source pixels. */
data class FxStereoDepthOptions(val maxDimension: Int = 256, val searchRadiusPixels: Int = 16) {
    init { require(maxDimension in 16..512); require(searchRadiusPixels in 1..32) }
    fun size(eyeWidth: Int, eyeHeight: Int): Pair<Int, Int> {
        require(eyeWidth > 0 && eyeHeight > 0)
        val scale = min(1.0, maxDimension.toDouble() / max(eyeWidth, eyeHeight))
        return max(1, (eyeWidth * scale).roundToInt()) to max(1, (eyeHeight * scale).roundToInt())
    }
}
data class FxStereoOptions(
    val mode: FxStereoMode = FxStereoMode.FLAT_LEFT,
    val glasses: FxAnaglyph = FxAnaglyph.RED_CYAN,
    /** 0 = left camera, 1 = right camera. VIEWPOINT synthesizes positions between them. */
    val viewPosition: Float = .5f,
    val depth: FxStereoDepthOptions = FxStereoDepthOptions(),
    val lensProfile: FxStereoLensProfile = FxStereoLensProfile(),
) { init { require(viewPosition.isFinite() && viewPosition in 0f..1f) } }

/**
 * Portable accelerometer/gravity-to-viewpoint controller. The host owns sensor subscription/lifecycle.
 * Update on one host thread, pass the returned immutable value to the GL thread. No position tracking.
 */
class FxStereoTiltController(val maxTiltDegrees: Float = 15f, val smoothingSeconds: Float = .15f) {
    init {
        require(maxTiltDegrees.isFinite() && maxTiltDegrees in 1f..60f)
        require(smoothingSeconds.isFinite() && smoothingSeconds in 0f..2f)
    }
    var viewPosition: Float = .5f; private set
    private var timestamp = -1L
    private var gravity = floatArrayOf(0f, 0f, 0f)
    private var neutral = 0f
    private var angle = 0f
    private var rotation = -1

    fun updateAcceleration(x: Float, y: Float, z: Float, timestampNanos: Long, displayRotationDegrees: Int = 0): Float {
        require(displayRotationDegrees in setOf(0, 90, 180, 270))
        val magnitude = hypot(hypot(x.toDouble(), y.toDouble()), z.toDouble())
        if (timestampNanos < 0 || timestampNanos <= timestamp || !magnitude.isFinite() || magnitude < .1 || magnitude > 100.0)
            return viewPosition
        val initial = timestamp < 0
        val dt = if (initial) 0.0 else (timestampNanos - timestamp) / 1e9
        val mix = if (initial || smoothingSeconds == 0f) 1f else (1.0 - exp(-dt / smoothingSeconds)).toFloat()
        val incoming = floatArrayOf(x, y, z)
        for (i in 0..2) gravity[i] += (incoming[i] - gravity[i]) * mix
        timestamp = timestampNanos
        val sx = when (displayRotationDegrees) { 90 -> gravity[1]; 180 -> -gravity[0]; 270 -> -gravity[1]; else -> gravity[0] }
        val sy = when (displayRotationDegrees) { 90 -> -gravity[0]; 180 -> -gravity[1]; 270 -> gravity[0]; else -> gravity[1] }
        angle = atan2(sx, hypot(sy, gravity[2]))
        if (initial || rotation != displayRotationDegrees) neutral = angle
        rotation = displayRotationDegrees
        viewPosition = (.5f + .5f * (angle - neutral) / Math.toRadians(maxTiltDegrees.toDouble()).toFloat()).coerceIn(0f, 1f)
        return viewPosition
    }
    fun recenter() { neutral = angle; viewPosition = .5f }
    fun reset() { timestamp = -1L; gravity.fill(0f); neutral = 0f; angle = 0f; rotation = -1; viewPosition = .5f }
}
