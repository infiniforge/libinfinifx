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
            float taper = min(1.0, min(t, 1.0 - t) * 8.0);
            return taper * (.61 * angularNoise(t, 3.0, seed)
                          + .33 * angularNoise(t, 8.0, seed + 31.0)
                          + .16 * angularNoise(t, 23.0, seed + 62.0)
                          + .058 * angularNoise(t, 57.0, seed + 97.0));
        }

        float segmentDistance(vec2 point, vec2 a, vec2 b) {
            vec2 segment = b - a;
            float along = clamp(dot(point - a, segment) / max(dot(segment, segment), .0001), 0.0, 1.0);
            return distance(point, a + segment * along);
        }

        float traceX(float t, float seed, float segments) {
            float segment = t * segments;
            float low = floor(segment);
            return mix(channel(low / segments, seed),
                       channel(min(low + 1.0, segments) / segments, seed), fract(segment));
        }

        // Search the segments nearest the projected point, including the clipped leader tip.
        float traceDistance(vec2 point, vec2 start, vec2 axis, float spread,
                            float reach, float seed, float segments) {
            float lengthPx = length(axis);
            vec2 direction = axis / lengthPx;
            vec2 normal = vec2(-direction.y, direction.x);
            vec2 offset = point - start;
            float projection = dot(offset, direction) / lengthPx;
            float segment = min(floor(clamp(projection, 0.0, reach) * segments), segments - 1.0);
            float distancePx = 1e10;
            vec2 previous = vec2(0.0);
            int margin = segments > 32.0 && uSpectrum == 0 ? 3 : 1;
            for (int vertex = -3; vertex <= 4; ++vertex) {
                if (vertex < -margin || vertex > margin + 1) continue;
                float at = clamp((segment + float(vertex)) / segments, 0.0, reach);
                float x = at == reach ? traceX(at, seed, segments) : channel(at, seed);
                vec2 current = start + axis * at + normal * (x * spread);
                if (vertex > -margin) distancePx = min(distancePx, segmentDistance(point, previous, current));
                previous = current;
            }
            return distancePx;
        }

        vec2 tracePoint(vec2 start, vec2 axis, float at, float spread, float seed, float segments) {
            vec2 normal = normalize(vec2(-axis.y, axis.x));
            return start + axis * at + normal * (traceX(at, seed, segments) * spread);
        }

        // Three different falloffs approximate the hot channel, ionized sheath and scattered light.
        vec4 light(float distancePx, float radius, float strength, float white, float haloSize, vec3 color) {
            float core = (1.0 - smoothstep(max(0.0, radius - .65), radius + .65, distancePx)) * strength;
            float sheath = .48 * exp(-distancePx / (haloSize * .45));
            float bloom = (.10 + .18 * white) * exp(-distancePx / (haloSize * 1.55));
            float halo = min(.90, (sheath + bloom) * strength * uGlow);
            vec3 hotColor = mix(color, vec3(.96, .98, 1.0), white);
            return vec4(hotColor * core, core) + vec4(color * halo, halo) * (1.0 - core);
        }

        vec4 filament(vec2 point, vec2 root, vec2 axis, float spread, float reveal, float seed,
                      float haloSize, float glow, float returnPulse, vec3 color) {
            float lengthPx = length(axis);
            if (reveal <= 0.0 || lengthPx < 1.0) return vec4(0.0);
            vec2 direction = axis / lengthPx;
            vec2 offset = point - root;
            float along = dot(offset, direction);
            float across = dot(offset, vec2(-direction.y, direction.x));
            float padding = haloSize * 4.5;
            if (along < -padding || along > reveal * lengthPx + padding ||
                abs(across) > spread * 1.2 + padding) return vec4(0.0);
            float t = clamp(along / lengthPx, 0.0, reveal);
            float taper = pow(max(0.0, 1.0 - t), .62);
            float strength = clamp((glow + .76 * returnPulse) * taper, 0.0, 1.0);
            float distancePx = traceDistance(point, root, axis, spread, reveal, seed, 24.0);
            return light(distancePx, mix(.48, 1.32, returnPulse) * (.65 + .35 * taper),
                         strength, returnPulse * .90, haloSize, color);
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
            bool spectrum = uSpectrum != 0;
            float haloSize = spectrum ? min(7.0, 1.8 + .15 * spread) : min(24.0, 4.0 + .12 * spread);
            float padding = haloSize * 6.0;
            if (along < -padding || along > reach * lengthPx + padding ||
                abs(across) > spread * 2.8 + padding) return vec4(0.0);

            float seed = uSeed[slot];
            float onPath = clamp(t, 0.0, reach);
            vec2 point = vec2(along, across);
            vec2 trunk = vec2(lengthPx, 0.0);
            float distancePx = traceDistance(point, vec2(0.0), trunk, spread, reach, seed, 64.0);
            float front = uReturn[slot];
            float lit = smoothstep(front - .065, front + .011, onPath + .012);
            float pulse = lit * uFlash[slot];
            float heat = uAfterglow[slot] * lit;
            float forming = 1.0 - step(.999, reach);
            float leaderTip = exp(-abs(t - reach) * 52.0) * forming;
            float leader = .14 * (1.0 - step(.999, reach) * lit);
            float shock = pulse * exp(-abs(onPath - front) * 12.0) * step(.001, front);
            float strength = clamp(leader + .27 * leaderTip + .57 * heat + 1.35 * pulse + .2 * shock, 0.0, 1.0);
            float widthJitter = .9 + .16 * angularNoise(onPath, 17.0, seed + 122.0);
            float width = mix(.67, spectrum ? 1.85 : 2.65, min(1.0, pulse * 1.5)) *
                          widthJitter * mix(.79, 1.13, onPath);
            vec4 result = light(distancePx, width, strength, min(1.0, pulse * 1.8), haloSize, color);

            int branchCount = spectrum ? 3 : 6;
            for (int branch = 0; branch < branchCount; ++branch) {
                float b = float(branch);
                float branchSeed = seed + b * 37.0 + 67.0;
                float rootAt = .095 + b * (.77 / float(branchCount)) + .067 * noisePoint(b + 11.0, seed);
                float available = reach - rootAt;
                if (available <= 0.0) continue;
                // One long competing leader is flanked by uneven, shorter branches on both sides.
                float span = min(1.0 - rootAt, (branch == 1 ? .43 : .21) + .11 * noisePoint(b + 29.0, seed));
                float side = (branch % 2 == 0 ? -1.0 : 1.0) * (noisePoint(91.0, seed) < 0.0 ? -1.0 : 1.0);
                float drift = side * spread * (.99 + .55 * noisePoint(b + 49.0, seed));
                vec2 fork = vec2(span * lengthPx, drift);
                vec2 root = tracePoint(vec2(0.0), trunk, rootAt, spread, seed, 64.0);
                float forkSpread = min(length(fork) * .26, spread * .54);
                float reveal = min(1.0, available / span * (branch == 1 ? .76 : .89));
                float rootPulse = uFlash[slot] * smoothstep(front - .09, front - .02, rootAt);
                float branchGlow = .13 * forming + .28 * uAfterglow[slot] * step(front - .02, rootAt);
                vec4 line = filament(point, root, fork, forkSpread, reveal, branchSeed,
                                     haloSize * .58, branchGlow, rootPulse * .86, color);
                result = line + result * (1.0 - line.a);

                if (!spectrum && branch < 4) {
                    float junctionAt = .31 + .16 * noisePoint(b + 104.0, seed);
                    float offshootReveal = clamp((reveal - junctionAt) * 2.2, 0.0, 1.0);
                    vec2 junction = tracePoint(root, fork, junctionAt, forkSpread, branchSeed, 24.0);
                    vec2 offshoot = vec2(fork.x * .62, drift * .63 * (branch % 2 == 0 ? -1.0 : 1.0));
                    vec4 twig = filament(point, junction, offshoot, forkSpread * .48, offshootReveal,
                                         branchSeed + 193.0, haloSize * .34, branchGlow * .74, rootPulse * .59, color);
                    result = twig + result * (1.0 - twig.a);
                }
            }

            // A short upward streamer meets the main channel near attachment.
            if (!spectrum && reach > .68 && (forming > 0.0 || front > .68)) {
                vec2 junction = tracePoint(vec2(0.0), trunk, .84, spread, seed, 64.0);
                float reveal = smoothstep(.68, .89, reach);
                vec4 streamer = filament(point, trunk, junction - trunk, spread * .115,
                                         reveal, seed + 211.0, haloSize * .43, .17, pulse * .62, color);
                result += streamer * (1.0 - result.a);
            }
            return result;
        }

        void main() {
            vec2 start = uStart * uSize;
            vec2 end = uEnd * uSize;
            vec3 color = uColor;
            float spread = min(length(end - start) * .28, min(uSize.x, uSize.y) * .32);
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
