package org.infiniforge.fx.api

object BuiltinPresets {
    private fun chain(name: String, effect: String, parameters: Map<String, FxParameterValue> = emptyMap()): FxGraph = FxGraph(
        name = name, nodes = listOf(FxNode("effect", effect, parameters)),
        connections = listOf(FxConnection(FxGraph.SOURCE_NODE_ID, "effect", "image")),
        outputNodeId = "effect",
    )

    val all: Map<String, FxPreset> = listOf(
        FxPreset("neutral-pass-through", "Exact sampled copy with no effect nodes; source-only bypass.",
            FxGraph("neutral-pass-through", emptyList(), emptyList())),
        FxPreset("crt-classic", "Stylized output-space CRT shadow mask.", chain("crt-classic", "display:crt", mapOf(
            "mask" to FxParameterValue.EnumValue("shadow_mask"),
            "orientation" to FxParameterValue.EnumValue("vertical"),
            "maskStrength" to FxParameterValue.FloatValue(.42f),
            "maskPitch" to FxParameterValue.FloatValue(1.5f),
        ))),
        FxPreset("lcd-gameboy-dmg", "2-bit green-tinted grayscale on a 160x144 logical LCD grid.", chain("lcd-gameboy-dmg", "display:lcd", mapOf(
            "logicalWidth" to FxParameterValue.IntValue(160),
            "logicalHeight" to FxParameterValue.IntValue(144),
            "mode" to FxParameterValue.EnumValue("grayscale"),
            "grayscaleBits" to FxParameterValue.EnumValue("2"),
            "grayscaleTint" to FxParameterValue.VectorValue(listOf(.32f, .72f, .35f)),
            "grayscaleDarkColor" to FxParameterValue.VectorValue(listOf(.06f, .14f, .06f)),
            "grayscaleLightColor" to FxParameterValue.VectorValue(listOf(.48f, .64f, .36f)),
            "subpixelLayout" to FxParameterValue.EnumValue("none"),
            "pixelGap" to FxParameterValue.FloatValue(.04f),
            "pixelGapTone" to FxParameterValue.EnumValue("lightest"),
        ))),
        FxPreset("water-over-image", "Autonomous calm-to-choppy procedural water refraction.", chain("water-over-image", "distort:water-refraction")),
        FxPreset("heat-haze", "Private evolving heat field refracts the input image.", chain("heat-haze", "distort:heat-ripple")),
        FxPreset("album-art-rotozoom", "Legacy preset name for generic image rotation and zoom with optional audio metadata response.", chain("album-art-rotozoom", "distort:rotozoom")),
        FxPreset("kaleidoscope", "Eight-sector reflected image kaleidoscope.", chain("kaleidoscope", "distort:kaleidoscope")),
        FxPreset(
            "lightning-spectrum", "Sixteen columns of lightning strikes sized by normalized audio bands.",
            FxGraph("lightning-spectrum", listOf(FxNode("spectrum", "generator:lightning-spectrum")), emptyList(), "spectrum"),
        ),
        FxPreset(
            "lightning-bolt", "Stepped leader and bright return stroke between configurable endpoints.",
            FxGraph("lightning-bolt", listOf(FxNode("bolt", "generator:lightning-bolt")), emptyList(), "bolt"),
        ),
        FxPreset(
            "lightning-beat", "Randomized strikes driven by audio onsets.",
            FxGraph("lightning-beat", listOf(FxNode("beat", "generator:lightning-beat")), emptyList(), "beat"),
        ),
        FxPreset(
            "audio-oscilloscope", "Audio waveform on a glowing transparent line, with an idle preview when waveform data is absent.",
            FxGraph("audio-oscilloscope", listOf(FxNode("scope", "generator:oscilloscope")), emptyList(), "scope"),
        ),
        FxPreset(
            "audio-parametric-curve", "Animated radial line art shaped by normalized low, mid, and high audio energy.",
            FxGraph("audio-parametric-curve", listOf(FxNode("curve", "generator:parametric-curve")), emptyList(), "curve"),
        ),
        FxPreset(
            "plasma", "Animated procedural plasma with classic, warm, or cool palettes and optional audio modulation.",
            FxGraph("plasma", listOf(FxNode("plasma", "generator:plasma")), emptyList(), "plasma"),
        ),
        FxPreset(
            "text-scroller", "Host-supplied text in a looping, angled scroller with a timed MTV Style title card.",
            FxGraph("text-scroller", listOf(FxNode("scroll", "generator:text-scroller")), emptyList(), "scroll"),
        ),
        FxPreset(
            "audio-fire-overlay", "Independent transparent fire generator composited over the input image.",
            FxGraph(
                "audio-fire-overlay",
                listOf(FxNode("flame", "generator:fire"), FxNode("over", "composite:blend")),
                listOf(FxConnection("source", "over", "base"), FxConnection("flame", "over", "overlay")),
                "over",
            ),
        ),
    ).associateBy { it.name }
}
