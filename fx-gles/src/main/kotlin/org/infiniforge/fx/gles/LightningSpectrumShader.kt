package org.infiniforge.fx.gles

/** Shared, original channel renderer for standalone, spectrum and beat strikes. */
internal object LightningSpectrumShader {
    const val LIGHTNING_SPECTRUM = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform int uSpectrum;
        uniform vec2 uSize;
        uniform vec2 uStart;
        uniform vec2 uEnd;
        uniform vec3 uColor;
        uniform float uPalette[24];
        uniform int uPaletteSize;
        uniform float uLevel[16];
        uniform float uSeed[16];
        uniform float uLeader[16];
        uniform float uReturn[16];
        uniform float uFlash[16];
        uniform float uAfterglow[16];
        uniform float uGlow;
        uniform float uMaxHeight;
        uniform float uBarGap;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        float noisePoint(float index, float seed) {
            vec3 p = fract(vec3(index, seed, index + seed) * vec3(.1031, .11369, .13787));
            p += dot(p, p.yzx + 19.19);
            return fract((p.x + p.y) * p.z) * 2.0 - 1.0;
        }

        float angularNoise(float t, float frequency, float seed) {
            float segment = t * frequency;
            float whole = floor(segment);
            return mix(noisePoint(whole, seed), noisePoint(whole + 1.0, seed), fract(segment));
        }

        float channel(float t, float seed) {
            float taper = min(1.0, min(t, 1.0 - t) * 6.0);
            return taper * (.52 * angularNoise(t, 5.0, seed)
                          + .33 * angularNoise(t, 13.0, seed + 31.0)
                          + .15 * angularNoise(t, 43.0, seed + 62.0));
        }

        float segmentDistance(vec2 point, vec2 a, vec2 b) {
            vec2 segment = b - a;
            float along = clamp(dot(point - a, segment) / max(dot(segment, segment), .0001), 0.0, 1.0);
            return distance(point, a + segment * along);
        }

        const float traceSegments = 48.0;

        float traceX(float t, float seed) {
            float segment = t * traceSegments;
            float low = floor(segment);
            return mix(channel(low / traceSegments, seed),
                       channel(min(low + 1.0, traceSegments) / traceSegments, seed), fract(segment));
        }

        // Returns linear-light premultiplied coverage of a channel segment and its halo.
        vec4 light(float distancePx, float radius, float strength, float white, float haloSize, vec3 color) {
            float core = (1.0 - smoothstep(max(0.0, radius - .65), radius + .65, distancePx)) * strength;
            float halo = exp(-distancePx / haloSize) * strength * uGlow * .37;
            vec4 glow = vec4(color * halo, halo);
            vec4 wire = vec4(mix(color, vec3(.93, .97, 1.0), white) * core, core);
            return wire + glow * (1.0 - core);
        }

        vec4 bolt(vec2 start, vec2 end, float spread, int slot, vec3 color) {
            float reach = uLeader[slot];
            vec2 axis = end - start;
            float lengthPx = length(axis);
            if (reach <= 0.0 || lengthPx < .5) return vec4(0.0);

            vec2 direction = axis / lengthPx;
            vec2 relative = vUv * uSize - start;
            float along = dot(relative, direction);
            float across = dot(relative, vec2(-direction.y, direction.x));
            float t = along / lengthPx;
            float haloSize = min(10.0, 2.7 + .055 * spread);
            float padding = haloSize * 5.0;
            if (along < -padding || along > reach * lengthPx + padding ||
                abs(across) > spread * 2.0 + padding) return vec4(0.0);

            float seed = uSeed[slot];
            float onPath = clamp(t, 0.0, reach);
            vec2 point = vec2(along, across);
            float segment = min(floor(onPath * traceSegments), traceSegments - 1.0);
            float distancePx = 1e10;
            vec2 previous = vec2(0.0);
            for (int vertex = -1; vertex <= 2; ++vertex) {
                float at = clamp((segment + float(vertex)) / traceSegments, 0.0, reach);
                float x = at == reach ? traceX(at, seed) : channel(at, seed);
                vec2 current = vec2(at * lengthPx, x * spread);
                if (vertex > -1) distancePx = min(distancePx, segmentDistance(point, previous, current));
                previous = current;
            }
            float front = uReturn[slot];
            float lit = step(front - .003, onPath);
            float pulse = lit * uFlash[slot];
            float heat = uAfterglow[slot] * mix(lit, 1.0, step(front, .001));
            float leaderTip = exp(-abs(t - reach) * 35.0) * (1.0 - step(.999, reach));
            float leader = .16 * (1.0 - step(.999, reach) * lit);
            float strength = clamp(leader + .14 * leaderTip +
                                   .49 * heat + pulse, 0.0, 1.0);
            float width = mix(.66, 1.7, pulse) * mix(.73, 1.0, 1.0 - onPath * onPath);
            vec4 result = light(distancePx, width, strength, pulse, haloSize, color);

            for (int branch = 0; branch < 3; ++branch) {
                float b = float(branch);
                float root = .19 + b * .22 + .07 * noisePoint(b, seed);
                float span = .16 + .075 * noisePoint(b + 17.0, seed);
                float forkT = (t - root) / span;
                if (reach < root || forkT <= 0.0 || forkT >= 1.0) continue;
                float side = noisePoint(b + 23.0, seed) < 0.0 ? -1.0 : 1.0;
                float forkSpread = spread * (1.0 + .32 * noisePoint(b + 39.0, seed));
                float forkX = traceX(root, seed) * spread +
                    forkSpread * (side * forkT + .45 * channel(forkT, seed + b * 11.0 + 89.0));
                float revealed = smoothstep(forkT - .08, forkT + .08, (reach - root) / span);
                float taper = (1.0 - forkT) * revealed;
                float branchPulse = uFlash[slot] * step(front, root);
                float branchLight = taper * (.22 * strength + .43 * branchPulse);
                float forkSlope = forkSpread / max(1.0, span * lengthPx);
                float forkDistance = abs(across - forkX) * inversesqrt(1.0 + forkSlope * forkSlope);
                vec4 fork = light(forkDistance, .8, branchLight, branchPulse * .5, haloSize * .64, color);
                result += fork * (1.0 - result.a);
            }
            return result;
        }

        void main() {
            vec2 start = uStart * uSize;
            vec2 end = uEnd * uSize;
            vec3 color = uColor;
            float spread = min(length(end - start) * .16, min(uSize.x, uSize.y) * .19);
            int slot = 0;
            float edge = 1.0;
            if (uSpectrum != 0) {
                float bandX = vUv.x * 16.0;
                slot = clamp(int(bandX), 0, 15);
                float cell = uSize.x / 16.0;
                float center = (float(slot) + .5) * cell;
                start = vec2(center, max(2.0, uSize.y * .025));
                end = start + vec2(0.0, uSize.y * .95 * uMaxHeight * uLevel[slot]);
                spread = min(cell * (.39 - .37 * uBarGap), length(end - start) * .19);
                edge = 1.0 - smoothstep(.33 - .3 * uBarGap, .5, abs(bandX - float(slot) - .5));
                if (uPaletteSize > 0) {
                    int index = (slot % uPaletteSize) * 3;
                    color = vec3(uPalette[index], uPalette[index + 1], uPalette[index + 2]);
                } else {
                    color = .52 + .48 * cos(6.2831853 * (float(slot) / 16.0 + vec3(0.0, .67, .34)));
                }
            }
            vec4 value = bolt(start, end, spread, slot, color) * edge;
            fragColor = fxFromLinearPremul(value, uOutputAlphaMode, uOutputColorEncoding);
        }
    """
}
