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

    private val strikeStyle = listOf(
        v("afterglowColor", listOf(.12f, .42f, 1f), 0f, 1f, "Linear RGB color of the fading channel."),
        f("afterglowSeconds", .34f, .08f, .8f, "seconds", "Duration of the visible channel after the return stroke."),
        f("glow", 1f, 0f, 2f, description = "Intensity of the colored halo around the channel."),
    )

    val descriptors = listOf(
        FxEffectDescriptor(
            id = "core:passthrough", version = 1, title = "Pass through",
            description = "Copies the input image without visual processing.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
        ),
        FxEffectDescriptor(
            id = "color:hue-shift", version = 2, title = "Hue shift",
            description = "Shifts or continuously cycles the hue of the preceding image while preserving saturation, value, and transparency.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            needsHistory = true,
            parameters = listOf(
                i("degrees", 0, -180, 180, "degrees", "Fixed hue offset and starting angle for Auto rotate."),
                b("autoRotate", false, "Continuously cycle hue around the color wheel."),
                i("rotationSpeed", 60, -360, 360, "degrees/s", "Auto rotate speed. Negative values reverse direction. Zero holds the current angle."),
            ),
        ),
        FxEffectDescriptor(
            id = "display:crt", version = 3, title = "CRT phosphor mask",
            description = "Applies an anti-aliased output-space phosphor mask independent of source resolution. Shadow-mask mode uses triangular RGB dots; slot mode uses staggered vertical RGB slots; aperture grille uses continuous RGB stripes.",
            category = FxEffectCategory.DISPLAY, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            parameters = listOf(
                e("mask", "shadow_mask", listOf("none", "aperture_grille", "shadow_mask", "slot_mask"), "Choose triangular RGB phosphor dots or a grille/slot stripe mask."),
                e("orientation", "vertical", listOf("vertical", "horizontal"), "Direction of the RGB subpixel triads."),
                e("subpixelOrder", "rgb", listOf("rgb", "bgr"), "Color order within each phosphor triad."),
                f("maskStrength", .42f, 0f, 1f, description = "Mask blend; 1 applies full phosphor isolation and dark gaps."),
                f("maskPitch", 1.5f, 1f, 16f, "output pixels", "Spacing of adjacent phosphors or stripes in output pixels."),
            ),
        ),
        FxEffectDescriptor(
            id = "display:lcd", version = 4, title = "LCD panel",
            description = "Resamples the connected image to a configurable logical pixel grid, quantizes grayscale or color, and anti-aliases pixel and optional RGB subpixel gaps.",
            category = FxEffectCategory.DISPLAY, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            parameters = listOf(
                i("logicalWidth", 160, 1, 4096, "pixels", "Number of simulated LCD pixels across the output."),
                i("logicalHeight", 144, 1, 4096, "pixels", "Number of simulated LCD pixels down the output."),
                e("mode", "grayscale", listOf("grayscale", "color"), "Quantize linear-light luminance with a tint, or quantize RGB color."),
                e("grayscaleBits", "2", listOf("1", "2", "4", "8"), "Grayscale bit depth; used in grayscale mode."),
                e("colorBits", "8", listOf("1", "2", "4", "5", "6", "8"), "Bits per color channel; used in color mode."),
                v("grayscaleTint", listOf(.32f, .72f, .35f), 0f, 1f, "Legacy linear RGB light-color tint for grayscale mode."),
                v("grayscaleDarkColor", listOf(0f, 0f, 0f), 0f, 1f, "Linear RGB color for the darkest monochrome pixel."),
                v("grayscaleLightColor", listOf(.32f, .72f, .35f), 0f, 1f, "Linear RGB color for the lightest monochrome pixel and light panel gaps."),
                e("subpixelLayout", "none", listOf("none", "rgb_vertical", "bgr_vertical", "rgb_horizontal", "bgr_horizontal"), "LCD subpixel order and direction within each logical pixel."),
                f("pixelGap", .04f, 0f, .4f, description = "Separator width as a fraction of each logical pixel; edges are coverage anti-aliased."),
                e("pixelGapTone", "lightest", listOf("darkest", "lightest"), "Separator fill: darkest for emissive/black-matrix gaps, or the panel's brightest backlight tint for filter-style displays."),
            ),
        ),
        FxEffectDescriptor(
            id = "distort:rotozoom", version = 1, title = "Rotozoom",
            description = "Continuously rotates a connected image at a steady speed; optional beat phase gently pulses zoom, with smoothed bass energy as a fallback.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            metadataInterests = setOf("audio.lowEnergy", "audio.bpm", "audio.beatPhase"),
            parameters = listOf(
                f("zoom", 1.08f, .5f, 2.5f, description = "Base image scale around the center."),
                f("zoomPulse", .16f, 0f, .6f, description = "Autonomous zoom breathing amount."),
                f("rotationSpeed", .32f, -4f, 4f, "rad/s", "Continuous rotation speed."),
                f("audioGain", .65f, 0f, 2f, description = "Amount of beat-synced zoom pulse; smoothed bass response is used when beat phase is unavailable. Zero disables it."),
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
            id = "distort:water-refraction", version = 2, title = "Water refraction",
            description = "Animated multiscale procedural water surface visibly refracts the connected image with bounded UV displacement.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            metadataInterests = setOf("audio.lowEnergy", "audio.onset"),
            parameters = listOf(
                f("depth", .42f, 0f, 1f, description = "Apparent water depth."),
                f("waveScale", 6f, 1f, 32f, "waves", "Spatial wave scale."),
                f("waveSpeed", .9f, 0f, 4f, "relative", "Autonomous animation speed."),
                f("roughness", .35f, 0f, 1f, description = "Multiscale choppy detail."),
                f("irregularity", .82f, 0f, 1f, description = "Breaks regular crests into uneven shapes with smoothly moving multiscale noise."),
                f("distortion", .035f, 0f, .08f, "UV", "Maximum bounded refraction displacement."),
                b("caustics", true, "Add a subtle, optional surface highlight."),
                f("audioGain", 0f, 0f, 2f, description = "Optional bass/onset modulation; zero disables audio response."),
            ),
        ),
        FxEffectDescriptor(
            id = "distort:heat-ripple", version = 1, title = "Heat ripple",
            description = "An evolving heat field and moving, multiscale shimmer noise refract the connected image with bounded heat-haze distortion.",
            category = FxEffectCategory.TRANSFORMER, inputPorts = listOf(FxInputPort("image", fallbackToSource = true)),
            metadataInterests = setOf("audio.lowEnergy", "audio.onset"), needsHistory = true, predictablePassCount = 3,
            parameters = listOf(
                i("simulationSize", 128, 64, 512, "cells", "Square private heat-field resolution."),
                f("cooling", 1.8f, .1f, 8f, "s^-1", "Heat decay rate."),
                f("turbulence", .35f, 0f, 1f, description = "Controls how irregularly the moving heat shimmer breaks up."),
                f("refraction", .035f, 0f, .08f, "UV", "Maximum image displacement."),
                f("audioGain", .6f, 0f, 3f, description = "Optional bass and onset injection gain."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:fire", version = 3, title = "Fire",
            description = "Animated demoscene-style rising heat field rendered as a transparent flame layer with real-time audio-lifted rise.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.rms", "audio.peak", "audio.lowEnergy", "audio.midEnergy", "audio.highEnergy", "audio.onset"),
            needsHistory = true, predictablePassCount = 3,
            parameters = listOf(
                i("simulationSize", 128, 64, 512, "cells", "Square private heat-field resolution."),
                f("intensity", 1f, 0f, 2f, description = "Flame brightness and opacity; this does not change plume height."),
                f("buoyancy", .22f, .05f, .5f, "rise", "Vertical heat-propagation rate. Increase this for taller flames without changing brightness or fuel."),
                f("audioLift", .8f, 0f, 2f, description = "How much live RMS, peak, frequency-band, and onset activity increases flame rise."),
                f("turbulence", 1f, 0f, 1f, description = "Side-to-side breakup and flicker as hot cells rise."),
                f("cooling", 1.6f, .1f, 8f, "s^-1", "Heat decay rate."),
                f("audioGain", .8f, 0f, 3f, description = "Optional bass and onset fuel injection; independent from flame height."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:lightning-spectrum", version = 2, title = "Lightning spectrum",
            description = "Maps 16 frequency bands to the height of staggered lightning strikes.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.bands", "fx.palette"), needsHistory = true,
            parameters = listOf(
                f("gain", 2.6f, 0f, 5f, description = "Amplification applied to normalized spectrum bands."),
                f("maxHeight", .88f, .1f, 1f, description = "Maximum lightning column height as a fraction of the output."),
                f("barGap", .14f, 0f, .4f, description = "Space between adjacent full-width frequency columns."),
                f("glow", .9f, 0f, 2f, description = "Intensity of the colored halo around each channel."),
                f("idleHeight", .04f, 0f, .2f, description = "Minimum band height. Zero lets silent bands disappear."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:lightning-bolt", version = 1, title = "Lightning bolt",
            description = "Draws a stepped leader from start to end, a bright reverse stroke, then a colored afterglow.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("fx.lightning.ageSeconds"),
            parameters = listOf(
                v("start", listOf(.36f, .94f), 0f, 1f, "Start X/Y in output coordinates, with Y increasing upward."),
                v("end", listOf(.64f, .08f), 0f, 1f, "End X/Y in output coordinates, with Y increasing upward."),
                f("periodSeconds", 2.4f, 1.2f, 8f, "seconds", "Time between strikes when no explicit strike age is supplied."),
                b("reflash", true, "Add a weaker second return stroke along the same channel."),
            ) + strikeStyle,
        ),
        FxEffectDescriptor(
            id = "generator:lightning-beat", version = 2, title = "Beat lightning",
            description = "Strikes between randomized endpoints on detected musical attacks.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(), needsHistory = true,
            metadataInterests = setOf("audio.onset"),
            parameters = strikeStyle + listOf(
                f("sensitivity", .66f, 0f, 1f, description = "Higher sensitivity accepts subtler attacks."),
                i("cooldownMs", 52, 30, 400, "ms", "Minimum spacing between this layer’s strikes."),
                f("strengthResponse", .8f, 0f, 1f, description = "How much attack strength changes strike size and brightness."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:oscilloscope", version = 1, title = "Audio oscilloscope",
            description = "Draws a signed audio waveform as a glowing, transparent line; uses a small animated trace when waveform data is absent.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.waveform"),
            parameters = listOf(
                f("amplitude", .86f, 0f, 1.5f, description = "Vertical scale of the normalized waveform."),
                f("lineWidth", 1.8f, .5f, 8f, "output pixels", "Core trace width."),
                f("glow", .55f, 0f, 3f, description = "Soft halo around the trace."),
                f("idleFrequency", 1.5f, .25f, 8f, "cycles", "Preview waveform frequency when no samples are supplied."),
                v("color", listOf(.12f, .92f, .86f), 0f, 1f, "Linear RGB trace color."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:parametric-curve", version = 1, title = "Audio parametric curve",
            description = "Draws an animated radial line-art curve shaped by low, mid, and high audio energy.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.lowEnergy", "audio.midEnergy", "audio.highEnergy"),
            parameters = listOf(
                i("lobes", 6, 2, 16, "lobes", "Primary rotational symmetry of the curve."),
                f("radius", .34f, .1f, .7f, description = "Base curve radius as a fraction of output height."),
                f("amplitude", .16f, 0f, .35f, description = "Radial displacement of the curve."),
                f("speed", .65f, -4f, 4f, "rad/s", "Curve rotation and phase speed."),
                f("audioGain", .8f, 0f, 3f, description = "How much audio energy changes the curve shape."),
                f("lineWidth", 1.8f, .5f, 8f, "output pixels", "Core curve width."),
                f("glow", .5f, 0f, 3f, description = "Soft halo around the curve."),
                v("color", listOf(.25f, .78f, 1f), 0f, 1f, "Linear RGB curve color."),
            ),
        ),
        FxEffectDescriptor(
            id = "generator:plasma", version = 1, title = "Plasma",
            description = "Generates an animated interference-field plasma with optional low-energy audio modulation.",
            category = FxEffectCategory.GENERATOR, inputPorts = emptyList(),
            metadataInterests = setOf("audio.lowEnergy"),
            parameters = listOf(
                e("palette", "classic", listOf("classic", "warm", "cool"), "Classic rainbow, warm ember, or cool blue palette."),
                f("scale", 3f, .5f, 12f, description = "Spatial frequency of the interference field."),
                f("speed", 1f, 0f, 4f, "cycles/s", "Autonomous animation speed."),
                f("audioGain", .5f, 0f, 3f, description = "Optional bass-energy speed modulation."),
                f("opacity", 1f, 0f, 1f, description = "Layer opacity for compositing over the previous chain."),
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
