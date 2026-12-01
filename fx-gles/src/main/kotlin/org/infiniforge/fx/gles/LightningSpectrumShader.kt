package org.infiniforge.fx.gles

/** Original procedural lightning spectrum shader; the host supplies normalized bands and time. */
internal object LightningSpectrumShader {
    const val LIGHTNING_SPECTRUM = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform vec4 uBands0;
        uniform vec4 uBands1;
        uniform vec4 uBands2;
        uniform vec4 uBands3;
        uniform int uBandCount;
        uniform int uAudioPresent;
        uniform float uTime;
        uniform float uSeed;
        uniform float uGain;
        uniform float uMaxHeight;
        uniform float uWidthScale;
        uniform float uGlow;
        uniform float uIdleHeight;
        uniform float uAnimationSpeed;
        uniform int uBranchCount;
        uniform vec3 uPalette0;
        uniform vec3 uPalette1;
        uniform vec3 uPalette2;
        uniform vec3 uPalette3;
        uniform vec3 uPalette4;
        uniform vec3 uPalette5;
        uniform vec3 uPalette6;
        uniform vec3 uPalette7;
        uniform int uPaletteCount;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        float hash(vec2 p) {
            p = fract(p * vec2(123.34, 456.21) + uSeed);
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float sampleBand(int index) {
            if (index < 4) return uBands0[index];
            if (index < 8) return uBands1[index - 4];
            if (index < 12) return uBands2[index - 8];
            return uBands3[index - 12];
        }

        vec3 samplePalette(int index) {
            if (index == 0) return uPalette0;
            if (index == 1) return uPalette1;
            if (index == 2) return uPalette2;
            if (index == 3) return uPalette3;
            if (index == 4) return uPalette4;
            if (index == 5) return uPalette5;
            if (index == 6) return uPalette6;
            return uPalette7;
        }

        float randomSignal(float coordinate, float key) {
            float segment = floor(coordinate);
            float phase = fract(coordinate);
            float sampleA = hash(vec2(key, segment));
            float sampleB = hash(vec2(key, segment + 1.0));
            return mix(sampleA, sampleB, phase) - 0.5;
        }

        float spineAt(float y, float slot, float animationTime) {
            float strikeEpoch = floor(animationTime * 6.5);
            float microEpoch = floor(animationTime * 26.0);
            float strikeKeyA = slot * 29.17 + strikeEpoch * 17.83;
            float strikeKeyB = slot * 43.71 + strikeEpoch * 23.41;
            float microKey = slot * 61.19 + microEpoch * 11.27;

            // Ground the base of the lightning discharge at the column center.
            float taper = clamp(y * 4.5, 0.12, 1.0);

            // Multiscale stepped leader displacement: macro kinks + intermediate jagged steps.
            float coarseKink = randomSignal(y * 11.0, strikeKeyA) * 0.52;
            float stepKink = randomSignal(y * 27.0, strikeKeyB) * 0.22;
            float broadJitter = (coarseKink + stepKink) * taper;

            // Fine high-frequency stepped detail + high-speed electric plasma crackle.
            float fineStep = randomSignal(y * 53.0, strikeKeyB + 57.0) * 0.11;
            float crackle = randomSignal(y * 91.0, microKey) * 0.05;
            float fineJitter = (fineStep + crackle) * taper;

            return 0.5 + broadJitter + fineJitter;
        }

        void main() {
            const float bandsAcross = 16.0;
            float animationTime = uTime * clamp(uAnimationSpeed, 0.0, 40.0);
            int branchCount = clamp(uBranchCount, 1, 8);
            float contentX = (vUv.x - 0.5) / clamp(uWidthScale, 0.5, 1.0) + 0.5;
            if (contentX < 0.0 || contentX > 1.0) {
                fragColor = vec4(0.0);
                return;
            }
            int slot = min(int(floor(contentX * bandsAcross)), 15);
            float cellX = fract(contentX * bandsAcross);
            // Slot noise changes discretely at each band seam; cap its derivative footprint to local pixel scale.
            float bandPixelAa = max(fwidth(contentX) * bandsAcross, 0.00001);
            float sourceBand = 0.0;
            if (uBandCount > 0) {
                int sourceIndex = min(int((float(slot) + 0.5) * float(uBandCount) / bandsAcross), uBandCount - 1);
                sourceBand = sampleBand(sourceIndex);
            }
            float idlePulse = 0.44 + 0.56 * (randomSignal(animationTime * 1.7 + float(slot) * 0.37, float(slot) + 101.0) + 0.5);
            float level = uAudioPresent == 1
                ? clamp(max(sourceBand, 0.0) * uGain, 0.0, 1.0)
                : clamp(uIdleHeight * idlePulse, 0.0, 1.0);
            float height = uMaxHeight * level;
            if (height <= 0.000001) {
                fragColor = vec4(0.0);
                return;
            }
            float y = vUv.y / height;
            float yAa = max(fwidth(y), 0.00001);
            float insideHeight = step(0.0, y) * step(y, 1.0);
            float spine = spineAt(y, float(slot), animationTime);
            float spineDistance = abs(cellX - spine);
            float spineAa = clamp(fwidth(spineDistance), bandPixelAa, bandPixelAa * 2.0);
            float core = 1.0 - smoothstep(spineAa * 0.08, spineAa * 0.72, spineDistance);
            float outline = 1.0 - smoothstep(spineAa * 0.48, spineAa * 0.98, spineDistance);
            float halo = exp(-spineDistance / (spineAa * 3.0));
            float forkCore = 0.0;
            float forkOutline = 0.0;
            float forkHalo = 0.0;

            float strikeEpoch = floor(animationTime * 6.5);

            // Each thin side branch gets a shorter secondary twig for a fuller, forked silhouette.
            for (int branch = 0; branch < 8; branch++) {
                if (branch < branchCount) {
                    float branchId = float(branch);
                    float branchSeed = strikeEpoch * 17.0 + float(slot) * 31.0 + branchId * 11.0;
                    float start = 0.12 + 0.72 * hash(vec2(branchSeed, 3.0 + branchId));
                    float branchLength = 0.14 + 0.22 * hash(vec2(branchSeed + 7.0, 5.0 + branchId));
                    float side = hash(vec2(branchSeed + 3.0, 8.0 + branchId)) < 0.5 ? -1.0 : 1.0;
                    float branchY = y - start;
                    float branchOrigin = spineAt(start, float(slot), animationTime);
                    float branchReach = (side > 0.0 ? 1.0 - branchOrigin : branchOrigin)
                        * (0.35 + 0.55 * hash(vec2(branchSeed + 1.0, 11.0 + branchId)));
                    float slope = branchReach / branchLength;
                    float branchJagged = randomSignal(branchY * 33.0, branchSeed + 23.0) * 0.12
                        + randomSignal(branchY * 71.0, branchSeed + 43.0) * 0.05;
                    float branchAttach = smoothstep(0.0, 0.03, branchY);
                    float branchX = branchOrigin + branchY * side * slope + branchJagged * branchAttach;
                    float branchRange = smoothstep(-yAa, yAa, branchY)
                        * (1.0 - smoothstep(branchLength - yAa, branchLength + yAa, branchY)) * insideHeight;
                    float branchTaper = 1.0 - smoothstep(branchLength * 0.55, branchLength, branchY);
                    float branchDistance = abs(cellX - branchX);
                    float branchAa = clamp(fwidth(branchDistance), bandPixelAa, bandPixelAa * 2.0);
                    float branchLine = (1.0 - smoothstep(branchAa * 0.08, branchAa * 0.72, branchDistance)) * branchRange * branchTaper;
                    float branchEdge = (1.0 - smoothstep(branchAa * 0.48, branchAa * 0.98, branchDistance)) * branchRange * branchTaper;
                    float branchLight = exp(-branchDistance / (branchAa * 3.0)) * branchRange * branchTaper;
                    forkCore = max(forkCore, branchLine * 0.68);
                    forkOutline = max(forkOutline, branchEdge * 0.74);
                    forkHalo = max(forkHalo, branchLight * 0.78);

                    float twigStart = branchLength * 0.42;
                    float twigY = branchY - twigStart;
                    float twigSide = side * (hash(vec2(branchSeed + 15.0, 19.0 + branchId)) < 0.5 ? -1.0 : 1.0);
                    float twigLength = branchLength * (0.28 + 0.28 * hash(vec2(branchSeed + 19.0, 23.0 + branchId)));
                    float twigJaggedAtStart = (randomSignal(twigStart * 33.0, branchSeed + 23.0) * 0.12
                        + randomSignal(twigStart * 71.0, branchSeed + 43.0) * 0.05) * smoothstep(0.0, 0.03, twigStart);
                    float twigOrigin = branchOrigin + twigStart * side * slope + twigJaggedAtStart;
                    float twigReach = (twigSide > 0.0 ? 1.0 - twigOrigin : twigOrigin)
                        * (0.35 + 0.55 * hash(vec2(branchSeed + 27.0, 29.0 + branchId)));
                    float twigSlope = twigReach / twigLength;
                    float twigJagged = randomSignal(twigY * 47.0, branchSeed + 37.0) * 0.08;
                    float twigAttach = smoothstep(0.0, 0.02, twigY);
                    float twigX = twigOrigin + twigY * twigSide * twigSlope + twigJagged * twigAttach;
                    float twigRange = smoothstep(-yAa, yAa, twigY)
                        * (1.0 - smoothstep(twigLength - yAa, twigLength + yAa, twigY)) * branchRange;
                    float twigTaper = 1.0 - smoothstep(twigLength * 0.5, twigLength, twigY);
                    float twigDistance = abs(cellX - twigX);
                    float twigAa = clamp(fwidth(twigDistance), bandPixelAa, bandPixelAa * 2.0);
                    float twigLine = (1.0 - smoothstep(twigAa * 0.08, twigAa * 0.72, twigDistance)) * twigRange * twigTaper;
                    float twigEdge = (1.0 - smoothstep(twigAa * 0.48, twigAa * 0.98, twigDistance)) * twigRange * twigTaper;
                    float twigLight = exp(-twigDistance / (twigAa * 3.0)) * twigRange * twigTaper;
                    forkCore = max(forkCore, twigLine * 0.42);
                    forkOutline = max(forkOutline, twigEdge * 0.48);
                    forkHalo = max(forkHalo, twigLight * 0.52);
                }
            }

            // High-voltage discharge dynamics: stroboscopic return-stroke burst + micro-crackle.
            float strokePhase = fract(animationTime * 6.5);
            float strikeFlash = exp(-strokePhase * 3.2);
            float microStrobe = 0.62 + 0.38 * hash(vec2(float(slot) * 17.3, floor(animationTime * 26.0)));
            float flicker = mix(0.52, 1.0, strikeFlash) * microStrobe;
            float activity = max(level, 0.08) * flicker;

            float outlineShape = max(outline, forkOutline) * insideHeight;
            float coreShape = max(core, forkCore) * insideHeight;
            halo = max(halo, forkHalo) * insideHeight;

            // Wide atmospheric corona bloom around the high-voltage discharge channel.
            float wideHalo = exp(-spineDistance * 15.0) * insideHeight;
            float totalGlow = (halo * 0.4 + wideHalo * 0.6) * activity * uGlow;

            float electric = clamp(coreShape * activity * uGlow * 1.15, 0.0, 1.0);
            float outlineAlpha = clamp(outlineShape * activity * uGlow * 0.82, 0.0, 1.0);
            float alpha = clamp(outlineAlpha + electric + totalGlow * 0.45, 0.0, 1.0);

            int paletteIndex = slot % max(uPaletteCount, 1);
            vec3 palette = fxSrgbDecode(samplePalette(paletteIndex));

            // Intense superheated white-hot core with a hint of electric tint, surrounded by vivid palette ionization.
            vec3 coreWhite = vec3(0.96, 0.98, 1.0);
            vec3 electricColor = mix(palette, coreWhite, clamp(coreShape * 0.95 + 0.05, 0.0, 1.0));

            vec3 premultiplied = clamp(
                palette * outlineAlpha + electricColor * electric + palette * totalGlow * 0.45,
                vec3(0.0), vec3(alpha)
            );
            fragColor = fxFromLinearPremul(vec4(premultiplied, alpha), uOutputAlphaMode, uOutputColorEncoding);
        }
    """
}
