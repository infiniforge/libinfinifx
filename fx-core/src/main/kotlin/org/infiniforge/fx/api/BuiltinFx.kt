package org.infiniforge.fx.api

object BuiltinFx {
    private fun f(name: String, default: Float, min: Float, max: Float, units: String = "", description: String) =
        FxParameterDescriptor(name, FxParameterType.FLOAT, FxParameterValue.FloatValue(default), min, max, units, description)
    private fun i(name: String, default: Int, min: Int, max: Int, units: String = "", description: String) =
        FxParameterDescriptor(name, FxParameterType.INT, FxParameterValue.IntValue(default), min.toFloat(), max.toFloat(), units, description)
    private fun b(name: String, default: Boolean, description: String) =
        FxParameterDescriptor(name, FxParameterType.BOOLEAN, FxParameterValue.BoolValue(default), description = description)
    private fun e(name: String, default: String, values: List<String>, description: String) =
        FxParameterDescriptor(name, FxParameterType.ENUM, FxParameterValue.EnumValue(default), description = description, enumValues = values)
    private fun v(name: String, default: List<Float>, min: Float, max: Float, description: String) =
        FxParameterDescriptor(name, FxParameterType.VECTOR, FxParameterValue.VectorValue(default), min, max, description = description)

    val descriptors = listOf(
        FxEffectDescriptor(
            id = "core:passthrough", version = 1, title = "Pass through",
            description = "Copies the input image without visual processing.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
        ),
        FxEffectDescriptor(
            id = "display:crt", version = 2, title = "CRT phosphor mask",
            description = "Applies an anti-aliased output-space phosphor mask independent of source resolution. Shadow-mask mode uses triangular RGB dots; slot mode uses staggered vertical RGB slots; aperture grille uses continuous RGB stripes.",
            category = FxEffectCategory.DISPLAY, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            parameters = listOf(
                e("mask", "shadow_mask", listOf("none", "aperture_grille", "shadow_mask", "slot_mask"), "Choose triangular RGB phosphor dots or a grille/slot stripe mask."),
                e("orientation", "vertical", listOf("vertical", "horizontal"), "Direction of the RGB subpixel triads."),
                f("maskStrength", .42f, 0f, 1f, description = "Mask blend; 1 applies full phosphor isolation and dark gaps."),
                f("maskPitch", 1.5f, 1f, 16f, "output pixels", "Spacing of adjacent phosphors or stripes in output pixels."),
            ),
        ),
        FxEffectDescriptor(
            id = "display:lcd", version = 3, title = "LCD panel",
            description = "Resamples the connected image to a configurable logical pixel grid, quantizes grayscale or color, and anti-aliases pixel and optional RGB subpixel gaps.",
            category = FxEffectCategory.DISPLAY, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            parameters = listOf(
                i("logicalWidth", 160, 1, 4096, "pixels", "Number of simulated LCD pixels across the output."),
                i("logicalHeight", 144, 1, 4096, "pixels", "Number of simulated LCD pixels down the output."),
                e("mode", "grayscale", listOf("grayscale", "color"), "Quantize linear-light luminance with a tint, or quantize RGB color."),
                e("grayscaleBits", "2", listOf("1", "2", "4", "8"), "Grayscale bit depth; used in grayscale mode."),
                e("colorBits", "8", listOf("1", "2", "4", "8"), "Bits per color channel; used in color mode."),
                v("grayscaleTint", listOf(.32f, .72f, .35f), 0f, 1f, "Linear RGB tint multiplier for grayscale mode."),
                e("subpixelLayout", "none", listOf("none", "rgb_vertical", "bgr_vertical", "rgb_horizontal", "bgr_horizontal"), "LCD subpixel order and direction within each logical pixel."),
                f("pixelGap", .04f, 0f, .4f, description = "Separator width as a fraction of each logical pixel; edges are coverage anti-aliased."),
                e("pixelGapTone", "lightest", listOf("darkest", "lightest"), "Separator fill: darkest for emissive/black-matrix gaps, or the panel's brightest backlight tint for filter-style displays."),
            ),
        ),
        FxEffectDescriptor(
            id = "distort:rotozoom", version = 1, title = "Rotozoom",
            description = "Continuously rotates and zooms a connected image; optional normalized RMS/onset response shifts zoom and rotation.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            metadataInterests = setOf("audio.rms", "audio.lowEnergy", "audio.onset"),
            parameters = listOf(
                f("zoom", 1.08f, .5f, 2.5f, description = "Base image scale around the center."),
                f("zoomPulse", .16f, 0f, .6f, description = "Autonomous zoom breathing amount."),
                f("rotationSpeed", .32f, -4f, 4f, "rad/s", "Continuous rotation speed."),
                f("audioGain", .65f, 0f, 2f, description = "Optional RMS, bass and onset response; zero disables it."),
                e("edgeMode", "mirror", listOf("clamp", "repeat", "mirror"), "Sampling behavior outside the transformed image."),
            ),
        ),
        FxEffectDescriptor(
            id = "distort:kaleidoscope", version = 1, title = "Kaleidoscope",
            description = "Reflects an input image into configurable radial symmetry sectors.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            parameters = listOf(
                i("segments", 8, 3, 16, "sectors", "Number of reflected radial sectors."),
                f("rotation", 0f, -3.141593f, 3.141593f, "radians", "Angular rotation of the symmetry pattern."),
                f("zoom", 1f, .5f, 2f, description = "Scale of the sampled image around the pattern center."),
                e("edgeMode", "mirror", listOf("clamp", "repeat", "mirror"), "Sampling behavior outside the transformed image."),
            ),
        ),
        FxEffectDescriptor(
            id = "distort:water-refraction", version = 1, title = "Water refraction",
            description = "Animated multiscale procedural height field refracts the image beneath a water surface.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            metadataInterests = setOf("audio.lowEnergy", "audio.onset"),
            parameters = listOf(
                f("depth", .42f, 0f, 1f, description = "Apparent water depth."),
                f("waveScale", 8f, 1f, 32f, "waves", "Spatial wave scale."),
                f("waveSpeed", .7f, 0f, 4f, "relative", "Autonomous animation speed."),
                f("roughness", .35f, 0f, 1f, description = "Multiscale choppy detail."),
                f("distortion", .012f, 0f, .08f, "UV", "Maximum bounded refraction displacement."),
                b("caustics", true, "Add a subtle, optional surface highlight."),
                f("audioGain", 0f, 0f, 2f, description = "Optional bass/onset modulation; zero disables audio response."),
            ),
        ),
        FxEffectDescriptor(
            id = "distort:heat-ripple", version = 1, title = "Heat ripple",
            description = "Own low-resolution heat simulation drives image refraction.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            metadataInterests = setOf("audio.lowEnergy", "audio.onset"), needsHistory = true, predictablePassCount = 3,
            parameters = listOf(
                i("simulationSize", 128, 64, 512, "cells", "Square private heat-field resolution."),
                f("cooling", 1.8f, .1f, 8f, "s^-1", "Heat decay rate."),
                f("turbulence", .35f, 0f, 1f, description = "Bounded seeded lateral variation."),
                f("refraction", .018f, 0f, .08f, "UV", "Maximum image displacement."),
                f("audioGain", .6f, 0f, 3f, description = "Optional bass and onset injection gain."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:fire", version = 1, title = "Fire",
            description = "Independent private heat field rendered as a premultiplied transparent flame layer.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.lowEnergy", "audio.onset"), needsHistory = true, predictablePassCount = 3,
            parameters = listOf(
                i("simulationSize", 128, 64, 512, "cells", "Square private heat-field resolution."),
                f("intensity", 1f, 0f, 2f, description = "Flame brightness and source strength."),
                f("cooling", 1.6f, .1f, 8f, "s^-1", "Heat decay rate."),
                f("audioGain", .8f, 0f, 3f, description = "Optional bass and onset injection gain."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:lightning-spectrum", version = 1, title = "Lightning spectrum",
            description = "Draws a full-width, 16-band frequency graph as animated colored lightning on a transparent layer.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.bands"),
            parameters = listOf(
                f("gain", 2.6f, 0f, 5f, description = "Amplification applied to normalized spectrum bands."),
                f("maxHeight", .88f, .1f, 1f, description = "Maximum lightning column height as a fraction of the output."),
                f("barGap", .14f, 0f, .4f, description = "Space between adjacent full-width frequency columns."),
                f("glow", .9f, 0f, 2f, description = "Colored body, electric core, and fork brightness."),
                f("idleHeight", .04f, 0f, .2f, description = "Small autonomous baseline when spectrum bands are absent or silent."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:text-scroller", version = 1, title = "Text scroller",
            description = "Scrolls host-supplied text in a selected Android font, with an MTV Style title card at the beginning and end of a timed item.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            parameters = listOf(
                e("fontFamily", "casual", listOf("casual", "cursive", "serif", "sans", "mono"), "Android font family used to rasterize the supplied text."),
                f("size", .22f, .05f, .8f, "output height", "Text height relative to the output height."),
                f("angle", 0f, -180f, 180f, "degrees", "Text-line rotation around the output center."),
                f("scrollSpeed", 120f, 0f, 2000f, "output pixels/s", "Leftward scroll speed; zero holds the text in place."),
                f("labelDurationSeconds", 8f, 5f, 10f, "seconds", "How long the MTV Style title is shown at the start and end of the supplied timed item."),
            ),
        ),
        FxEffectDescriptor(
            id = "composite:blend", version = 1, title = "Blend layers",
            description = "Composites base and overlay branches in explicit alpha or additive mode.",
            category = FxEffectCategory.COMPOSITOR, inputPorts = listOf(
                FxInputPort("base", fallbackToSource = true),
                FxInputPort("overlay"),
            ),
            parameters = listOf(
                e("mode", "alpha", listOf("alpha", "add"), "Layer blend rule."),
                f("opacity", 1f, 0f, 1f, description = "Overlay opacity."),
            ),
        ),
    )
    val byId: Map<String, FxEffectDescriptor> = descriptors.associateBy { it.id }
    /** Available image filters (transformers and display treatments), in stable built-in order. */
    val availableFilters: List<FxEffectDescriptor> = descriptors.filter {
        it.category == FxEffectCategory.TRANSFORMER || it.category == FxEffectCategory.DISPLAY
    }
    /** Available generators, in stable built-in order. */
    val availableGenerators: List<FxEffectDescriptor> = descriptors.filter {
        it.category == FxEffectCategory.GENERATOR
    }
}
