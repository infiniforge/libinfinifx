package org.infiniforge.fx.api

import java.util.Locale

enum class FxStereoPlatform { UNKNOWN, VIRTUAL_BOY, NINTENDO_3DS, MASTER_SYSTEM, NES }
enum class FxStereoPacking { MONO, SEPARATE, PARALLEL, CROSS_EYE, ANAGLYPH, FRAME_SEQUENTIAL, ROW_INTERLEAVED, COLUMN_INTERLEAVED, CYBERSCOPE, UNKNOWN }
enum class FxStereoEye { LEFT, RIGHT }
enum class FxStereoDetectionStatus { CONFIRMED, UNKNOWN, UNSUPPORTED }

/** Explicit, per-content core/video metadata. Console or aspect ratio alone never establishes packing. */
data class FxStereoHints(
    val platform: FxStereoPlatform = FxStereoPlatform.UNKNOWN,
    val coreOptions: Map<String, String> = emptyMap(),
    val packing: FxStereoPacking? = null,
    val glasses: FxAnaglyph? = null,
    val stereoEnabled: Boolean? = null,
    val separateEyeTextures: Boolean = false,
    /** Actual emulated shutter/control signal, not frame parity. */
    val shutterEye: FxStereoEye? = null,
    /** Region containing only the stereo image, excluding e.g. the 3DS bottom screen. */
    val imageRegion: FxRect? = null,
    /** Explicit eye crops also handle core padding/gaps and nonadjacent eye regions. */
    val leftEyeRegion: FxRect? = null,
    val rightEyeRegion: FxRect? = null,
) { init { require((leftEyeRegion == null) == (rightEyeRegion == null)) { "Supply both eye regions" } } }
data class FxStereoDetection(
    val status: FxStereoDetectionStatus,
    val packing: FxStereoPacking,
    val glasses: FxAnaglyph? = null,
    val reason: String,
    val requiresEyeRegions: Boolean = false,
    val imageRegion: FxRect? = null,
    val leftEyeRegion: FxRect? = null,
    val rightEyeRegion: FxRect? = null,
) {
    /** Bind an authoritative detection to textures. Sequential frames must go through a frame pairer. */
    fun bind(primary: FxTexture, secondary: FxTexture? = null, contentVersion: Long = 0L): FxStereoInput? {
        if (status != FxStereoDetectionStatus.CONFIRMED || requiresEyeRegions) return null
        val image = imageRegion?.let { primary.copy(uvRect = it) } ?: primary
        if (packing != FxStereoPacking.MONO && leftEyeRegion != null && rightEyeRegion != null) return FxStereoInput.Separate(
            primary.copy(uvRect = leftEyeRegion), primary.copy(uvRect = rightEyeRegion), contentVersion)
        return when (packing) {
            FxStereoPacking.MONO -> FxStereoInput.Separate(image, image, contentVersion)
            FxStereoPacking.SEPARATE -> secondary?.let { FxStereoInput.Separate(image, it, contentVersion) }
            FxStereoPacking.PARALLEL -> FxStereoInput.SideBySide(image, contentVersion = contentVersion)
            FxStereoPacking.CROSS_EYE -> FxStereoInput.SideBySide(image, FxStereoOrder.CROSS_EYE, contentVersion = contentVersion)
            FxStereoPacking.ANAGLYPH -> glasses?.let { FxStereoInput.Anaglyph(image, it, contentVersion) }
            else -> null
        }
    }
}

/** Recognizes explicit video contracts and known core options, never guesses from console name or pixels. */
object FxStereoDetector {
    fun detect(hints: FxStereoHints): FxStereoDetection {
        fun result(packing: FxStereoPacking, reason: String, glasses: FxAnaglyph? = hints.glasses,
            requireRegions: Boolean = false, allowImageRegion: Boolean = true): FxStereoDetection {
            val unsupported = packing in setOf(FxStereoPacking.ROW_INTERLEAVED, FxStereoPacking.COLUMN_INTERLEAVED, FxStereoPacking.CYBERSCOPE)
            val unknown = packing == FxStereoPacking.UNKNOWN || (packing == FxStereoPacking.ANAGLYPH && glasses == null)
            val crops = hints.leftEyeRegion != null && hints.rightEyeRegion != null
            return FxStereoDetection(
                if (unsupported) FxStereoDetectionStatus.UNSUPPORTED else if (unknown) FxStereoDetectionStatus.UNKNOWN else FxStereoDetectionStatus.CONFIRMED,
                packing, glasses, reason, requireRegions && !crops && (!allowImageRegion || hints.imageRegion == null),
                hints.imageRegion, hints.leftEyeRegion, hints.rightEyeRegion)
        }
        // Explicit user/core packing wins over heuristic hints, including disabled-core defaults.
        hints.packing?.let { return result(it, "Explicit source packing", hints.glasses ?: if (it == FxStereoPacking.ANAGLYPH) FxAnaglyph.RED_CYAN else null) }
        if (hints.stereoEnabled == false) return result(FxStereoPacking.MONO, "Core reports stereo disabled")
        if (hints.separateEyeTextures || (hints.leftEyeRegion != null && hints.rightEyeRegion != null))
            return result(FxStereoPacking.SEPARATE, "Separate eye textures/regions supplied")
        val options = hints.coreOptions.mapKeys { it.key.lowercase(Locale.ROOT) }
        fun option(name: String) = options[name]?.trim()?.lowercase(Locale.ROOT)
        if (hints.platform == FxStereoPlatform.VIRTUAL_BOY || "vb_3dmode" in options) {
            return when (option("vb_3dmode")) {
                "side-by-side", "sidebyside" -> result(FxStereoPacking.PARALLEL, "Beetle VB side-by-side output",
                    requireRegions = (option("vb_sidebyside_separation")?.let { it.toIntOrNull() != 0 } ?: false), allowImageRegion = false)
                "anaglyph" -> result(FxStereoPacking.ANAGLYPH, "Beetle VB anaglyph palette", hints.glasses ?: when (option("vb_anaglyph_preset")) {
                    "red & cyan", "red & electric cyan" -> FxAnaglyph.RED_CYAN
                    "red & blue" -> FxAnaglyph.RED_BLUE
                    "green & magenta" -> FxAnaglyph.GREEN_MAGENTA
                    "yellow & blue" -> FxAnaglyph.AMBER_BLUE
                    else -> null // Disabled/custom palettes cannot establish an eye mask.
                })
                "hli" -> result(FxStereoPacking.ROW_INTERLEAVED, "Core row-interleaved output needs deinterleaving before stereo conversion")
                "vli" -> result(FxStereoPacking.COLUMN_INTERLEAVED, "Core column-interleaved output needs deinterleaving before stereo conversion")
                "cyberscope" -> result(FxStereoPacking.CYBERSCOPE, "Core Cyberscope output requires its device-specific projection")
                else -> result(FxStereoPacking.UNKNOWN, "Virtual Boy core packing/palette must be supplied")
            }
        }
        if (hints.platform == FxStereoPlatform.NINTENDO_3DS || "citra_render_3d" in options) {
            val mode = option("citra_render_3d")
            return when (mode) {
                "off", "disabled", "off (2d)", "2d" -> result(FxStereoPacking.MONO, "3DS core reports 2D output")
                "side_by_side", "side_by_side_full", "side by side", "side by side (full)" -> result(
                    FxStereoPacking.PARALLEL, "3DS stereo top-screen output; exclude the touchscreen region", requireRegions = true)
                "anaglyph", "anaglyph (red/cyan)" -> result(FxStereoPacking.ANAGLYPH,
                    "3DS red/cyan top-screen output; exclude the touchscreen region", FxAnaglyph.RED_CYAN, true)
                "interlaced", "reverse_interlaced" -> result(FxStereoPacking.ROW_INTERLEAVED, "3DS core interleaving needs deinterleaving")
                else -> result(FxStereoPacking.UNKNOWN,
                    if (mode?.contains("cardboard") == true) "Supply explicit Cardboard eye regions and matching lens profile"
                    else "3DS top/bottom screens are not a stereo pair; supply the core's stereo layout")
            }
        }
        if (hints.platform in setOf(FxStereoPlatform.MASTER_SYSTEM, FxStereoPlatform.NES) && hints.shutterEye != null)
            return result(FxStereoPacking.FRAME_SEQUENTIAL, "Emulated 3D-glasses shutter signal identifies the current eye")
        return result(FxStereoPacking.UNKNOWN, "Supply per-content stereo packing or shutter metadata; console identity alone is insufficient")
    }
}

data class FxStereoEyePair<T>(val left: T, val right: T, val firstFrameNumber: Long, val lastFrameNumber: Long)

/** Pairs only adjacent, genuinely new opposite-eye frames; no frame-parity guessing. Payloads must be stable snapshots. */
class FxStereoFramePairer<T> {
    private data class Pending<T>(val number: Long, val eye: FxStereoEye, val value: T)
    private var pending: Pending<T>? = null
    private var lastNumber = -1L
    fun accept(frameNumber: Long, eye: FxStereoEye?, value: T, duplicate: Boolean = false): FxStereoEyePair<T>? {
        require(frameNumber >= 0)
        if (duplicate || frameNumber <= lastNumber) return null
        lastNumber = frameNumber
        if (eye == null) { pending = null; return null }
        val old = pending
        pending = Pending(frameNumber, eye, value)
        if (old == null || old.eye == eye || frameNumber - old.number != 1L) return null
        pending = null
        return if (eye == FxStereoEye.LEFT) FxStereoEyePair(value, old.value, old.number, frameNumber)
            else FxStereoEyePair(old.value, value, old.number, frameNumber)
    }
    /** Required at content changes, seeks, resets and video format/eye-phase discontinuities. */
    fun reset() { pending = null; lastNumber = -1L }
}
