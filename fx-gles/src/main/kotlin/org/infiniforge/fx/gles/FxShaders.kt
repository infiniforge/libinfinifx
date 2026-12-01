package org.infiniforge.fx.gles

internal object FxShaders {
    const val COLOR_HELPERS = """
        vec3 fxSrgbDecode(vec3 c) {
            bvec3 low = lessThanEqual(c, vec3(0.04045));
            vec3 a = c / 12.92;
            vec3 b = pow((c + 0.055) / 1.055, vec3(2.4));
            return mix(b, a, low);
        }
        vec3 fxSrgbEncode(vec3 c) {
            c = max(c, vec3(0.0));
            bvec3 low = lessThanEqual(c, vec3(0.0031308));
            vec3 a = c * 12.92;
            vec3 b = 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055;
            return clamp(mix(b, a, low), 0.0, 1.0);
        }
        vec3 fxDecode(vec3 c, int encoding) {
            return encoding == 0 ? c : fxSrgbDecode(c);
        }
        vec3 fxEncode(vec3 c, int encoding) {
            return encoding == 0 ? max(c, vec3(0.0)) : fxSrgbEncode(c);
        }
        vec4 fxToLinearPremul(vec4 c, int alphaMode, int encoding) {
            if (alphaMode == 0) c.a = 1.0;
            vec3 rgb = c.rgb;
            if (alphaMode == 2 && c.a > 0.000001) rgb /= c.a;
            return vec4(fxDecode(rgb, encoding) * c.a, c.a);
        }
        vec4 fxFromLinearPremul(vec4 c, int alphaMode, int encoding) {
            float alpha = clamp(c.a, 0.0, 1.0);
            if (alphaMode == 0) return vec4(fxEncode(c.rgb, encoding), 1.0);
            vec3 rgb = alpha > 0.000001 ? c.rgb / alpha : vec3(0.0);
            rgb = fxEncode(rgb, encoding);
            if (alphaMode == 2) rgb *= alpha;
            return vec4(rgb, alpha);
        }
        vec2 fxMapUv(vec2 uv, vec4 rect, int rotation) {
            if (rotation == 90) uv = vec2(uv.y, 1.0 - uv.x);
            else if (rotation == 180) uv = vec2(1.0 - uv.x, 1.0 - uv.y);
            else if (rotation == 270) uv = vec2(1.0 - uv.y, uv.x);
            return rect.xy + uv * rect.zw;
        }
    """

    const val VERTEX = """
        #version 300 es
        precision highp float;
        out vec2 vUv;
        void main() {
            float x = float((gl_VertexID << 1) & 2);
            float y = float(gl_VertexID & 2);
            vUv = vec2(x, y);
            gl_Position = vec4(x * 2.0 - 1.0, y * 2.0 - 1.0, 0.0, 1.0);
        }
    """

    const val COPY = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            vec4 src = texture(uInput, fxMapUv(vUv, uUvRect0, uOrientation0));
            if (uAlphaMode0 == uOutputAlphaMode && uColorEncoding0 == uOutputColorEncoding) {
                fragColor = src;
            } else {
                fragColor = fxFromLinearPremul(fxToLinearPremul(src, uAlphaMode0, uColorEncoding0),
                                               uOutputAlphaMode, uOutputColorEncoding);
            }
        }
    """

    const val CRT = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform vec2 uSourceSize;
        uniform float uScanline;
        uniform float uBeamWidth;
        uniform float uMaskStrength;
        uniform float uMaskPitch;
        uniform int uMask;
        uniform float uCurvature;
        uniform float uVignette;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            vec2 centered = vUv * 2.0 - 1.0;
            float r2 = dot(centered, centered);
            vec2 uv = vUv + centered * r2 * uCurvature;
            if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
                fragColor = vec4(0.0);
                return;
            }
            vec4 src = fxToLinearPremul(texture(uInput, fxMapUv(uv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            float row = fract(vUv.y * uSourceSize.y);
            float edge = abs(row - 0.5) * 2.0;
            float beam = 1.0 - uScanline * smoothstep(uBeamWidth, 1.0, edge);
            int triad = int(floor(gl_FragCoord.x / max(0.5, uMaskPitch))) % 3;
            vec3 mask = vec3(1.0 - uMaskStrength * 0.48);
            if (uMask != 0) {
                if (triad == 0) mask.r = 1.0;
                else if (triad == 1) mask.g = 1.0;
                else mask.b = 1.0;
                if (uMask == 2) mask *= 1.0 - 0.06 * sin(gl_FragCoord.y * 3.14159265);
            } else {
                mask = vec3(1.0);
            }
            float vignette = 1.0 - uVignette * smoothstep(0.15, 1.2, r2);
            fragColor = fxFromLinearPremul(vec4(src.rgb * beam * mask * vignette, src.a),
                                           uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val LCD = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform vec2 uSourceSize;
        uniform int uPalette;
        uniform float uContrast;
        uniform float uGamma;
        uniform float uPixelGap;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            vec2 pixel = floor(vUv * uSourceSize);
            vec2 local = fract(vUv * uSourceSize);
            vec2 uv = (pixel + vec2(0.5)) / uSourceSize;
            vec4 src = fxToLinearPremul(texture(uInput, fxMapUv(uv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            float alpha = src.a;
            vec3 straight = alpha > 0.000001 ? src.rgb / alpha : vec3(0.0);
            float lum = dot(straight, vec3(0.2126, 0.7152, 0.0722));
            lum = pow(clamp((lum - 0.5) * uContrast + 0.5, 0.0, 1.0), 1.0 / uGamma);
            vec3 color = straight;
            if (uPalette == 1) {
                color = vec3(lum);
            } else if (uPalette == 2) {
                float shade = floor(lum * 4.0);
                color = shade < 1.0 ? fxSrgbDecode(vec3(0.055, 0.14, 0.075))
                      : shade < 2.0 ? fxSrgbDecode(vec3(0.16, 0.31, 0.18))
                      : shade < 3.0 ? fxSrgbDecode(vec3(0.40, 0.53, 0.27))
                      : fxSrgbDecode(vec3(0.74, 0.80, 0.43));
            }
            float interior = step(uPixelGap * 0.5, local.x) * step(uPixelGap * 0.5, local.y)
                           * step(local.x, 1.0 - uPixelGap * 0.5) * step(local.y, 1.0 - uPixelGap * 0.5);
            color *= mix(1.0 - uPixelGap * 0.4, 1.0, interior);
            fragColor = fxFromLinearPremul(vec4(color * alpha, alpha), uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val ROTOZOOM = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform float uTime;
        uniform float uZoom;
        uniform float uZoomPulse;
        uniform float uRotation;
        uniform float uAudioPulse;
        uniform int uEdgeMode;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        vec2 wrapUv(vec2 uv) {
            if (uEdgeMode == 1) return fract(uv);
            if (uEdgeMode == 2) return 1.0 - abs(mod(uv, 2.0) - 1.0);
            return clamp(uv, vec2(0.001), vec2(0.999));
        }
        void main() {
            float breathing = 1.0 + uZoomPulse * sin(uTime * 0.73);
            float zoom = max(0.15, uZoom * breathing + uAudioPulse * 0.28);
            float angle = uRotation + uAudioPulse * 0.16;
            float c = cos(angle);
            float s = sin(angle);
            vec2 p = (vUv - vec2(0.5)) * zoom;
            vec2 uv = mat2(c, -s, s, c) * p + vec2(0.5);
            vec4 sampleColor = texture(uInput, fxMapUv(wrapUv(uv), uUvRect0, uOrientation0));
            vec4 linear = fxToLinearPremul(sampleColor, uAlphaMode0, uColorEncoding0);
            fragColor = fxFromLinearPremul(linear, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val KALEIDOSCOPE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform int uSegments;
        uniform float uRotation;
        uniform float uZoom;
        uniform int uEdgeMode;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        vec2 wrapUv(vec2 uv) {
            if (uEdgeMode == 1) return fract(uv);
            if (uEdgeMode == 2) return 1.0 - abs(mod(uv, 2.0) - 1.0);
            return clamp(uv, vec2(0.001), vec2(0.999));
        }
        void main() {
            const float tau = 6.28318530718;
            vec2 p = vUv - vec2(0.5);
            float radius = length(p) * uZoom;
            float sector = tau / float(max(3, uSegments));
            float angle = atan(p.y, p.x) + uRotation;
            float folded = abs(mod(angle + 0.5 * sector, sector) - 0.5 * sector);
            vec2 uv = vec2(0.5) + radius * vec2(cos(folded), sin(folded));
            vec4 sampleColor = texture(uInput, fxMapUv(wrapUv(uv), uUvRect0, uOrientation0));
            vec4 linear = fxToLinearPremul(sampleColor, uAlphaMode0, uColorEncoding0);
            fragColor = fxFromLinearPremul(linear, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val WATER = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform vec2 uInputSize;
        uniform float uTime;
        uniform float uDepth;
        uniform float uScale;
        uniform float uRoughness;
        uniform float uDistortion;
        uniform int uCaustics;
        uniform float uAudio;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        float heightAt(vec2 p, float t) {
            float broad =
                0.48 * sin(dot(p, vec2(1.0, 0.42)) * uScale + t * 0.73) +
                0.31 * sin(dot(p, vec2(-0.36, 1.0)) * uScale * 0.83 - t * 0.51) +
                0.21 * sin(dot(p, vec2(0.72, 0.91)) * uScale * 0.62 + t * 0.37);
            float chop =
                0.55 * sin(dot(p, vec2(1.0, 0.18)) * uScale * 2.7 + t * 1.31) *
                      sin(dot(p, vec2(-0.24, 1.0)) * uScale * 1.8 - t * 0.89);
            return broad * (1.0 - 0.62 * uRoughness) + chop * uRoughness;
        }
        void main() {
            vec2 p = vec2(vUv.x, vUv.y * (uInputSize.y / max(1.0, uInputSize.x)));
            float t = uTime;
            vec2 eps = 1.0 / max(vec2(1.0), uInputSize);
            float hx = heightAt(p + vec2(eps.x, 0.0), t) - heightAt(p - vec2(eps.x, 0.0), t);
            float hy = heightAt(p + vec2(0.0, eps.y), t) - heightAt(p - vec2(0.0, eps.y), t);
            float audioScale = 1.0 + clamp(uAudio, 0.0, 1.0);
            vec2 offset = vec2(hx, hy) * uDepth * uDistortion * audioScale * 3.0;
            vec2 uv = clamp(vUv + offset, vec2(0.001), vec2(0.999));
            vec4 color = fxToLinearPremul(texture(uInput, fxMapUv(uv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            if (uCaustics == 1) {
                float glint = pow(clamp(abs(hx * hy) * 18.0, 0.0, 1.0), 2.0) * 0.08;
                color.rgb += glint * color.a;
            }
            fragColor = fxFromLinearPremul(color, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val HEAT_STEP = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uField;
        uniform float uDt;
        uniform float uCooling;
        uniform float uEnergy;
        uniform float uBurst;
        uniform float uTurbulence;
        uniform float uSeed;
        uniform float uTime;
        out vec4 fragColor;
        float hash(vec2 p) {
            p = fract(p * vec2(123.34, 456.21) + uSeed);
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }
        void main() {
            vec4 old = texture(uField, vUv);
            vec2 velocity = old.gb * 2.0 - 1.0;
            vec2 drift = velocity * 0.12;
            vec4 advected = texture(uField, clamp(vUv - drift, vec2(0.002), vec2(0.998)));
            float noise = hash(vUv * 97.0 + uTime * 0.7) - 0.5;
            float baseSource = 1.0 - smoothstep(0.0, 0.13, vUv.y);
            float vent = 0.35 + 0.65 * hash(vec2(floor(vUv.x * 18.0), 2.0) + uSeed);
            float source = baseSource * vent * (0.38 + uEnergy * 0.75);
            vec2 burstPos = vec2(0.5 + noise * 0.14, 0.08);
            float burst = uBurst * exp(-dot((vUv - burstPos) * vec2(1.0, 2.6), (vUv - burstPos) * vec2(1.0, 2.6)) * 180.0);
            float temperature = max(0.0, advected.r * exp(-uCooling * uDt) + (source + burst) * uDt);
            float vx = clamp((advected.g * 2.0 - 1.0) * 0.985 + noise * uTurbulence * uDt * 0.18, -0.08, 0.08);
            float vy = clamp((advected.b * 2.0 - 1.0) * 0.99 + temperature * uDt * 0.10, -0.02, 0.16);
            fragColor = vec4(clamp(temperature, 0.0, 1.0), vx * 0.5 + 0.5, vy * 0.5 + 0.5, clamp(temperature, 0.0, 1.0));
        }
    """

    const val HEAT_RIPPLE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform sampler2D uField;
        uniform vec2 uFieldSize;
        uniform float uRefraction;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            vec2 e = 1.0 / max(uFieldSize, vec2(1.0));
            float l = texture(uField, vUv - vec2(e.x, 0.0)).r;
            float r = texture(uField, vUv + vec2(e.x, 0.0)).r;
            float d = texture(uField, vUv - vec2(0.0, e.y)).r;
            float u = texture(uField, vUv + vec2(0.0, e.y)).r;
            vec2 gradient = vec2(r - l, u - d);
            vec2 uv = clamp(vUv + gradient * uRefraction * vec2(16.0, 10.0), vec2(0.001), vec2(0.999));
            vec4 image = fxToLinearPremul(texture(uInput, fxMapUv(uv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            fragColor = fxFromLinearPremul(image, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val FIRE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uField;
        uniform float uIntensity;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            float h = texture(uField, vUv).r * uIntensity;
            float alpha = smoothstep(0.025, 0.32, h) * clamp(h * 1.45, 0.0, 1.0);
            vec3 color = mix(vec3(0.32, 0.015, 0.002), vec3(1.0, 0.12, 0.005), smoothstep(0.05, 0.55, h));
            color = mix(color, vec3(1.0, 0.76, 0.18), smoothstep(0.45, 0.95, h));
            color = mix(color, vec3(1.0), smoothstep(0.92, 1.2, h) * 0.32);
            vec4 linear = vec4(fxSrgbDecode(color) * alpha, alpha);
            fragColor = fxFromLinearPremul(linear, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val BLEND = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uBase;
        uniform sampler2D uOverlay;
        uniform float uOpacity;
        uniform int uMode;
        uniform int uAlphaMode0;
        uniform int uAlphaMode1;
        uniform int uColorEncoding0;
        uniform int uColorEncoding1;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            vec4 base = fxToLinearPremul(texture(uBase, fxMapUv(vUv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            vec4 overlay = fxToLinearPremul(texture(uOverlay, vUv), uAlphaMode1, uColorEncoding1) * uOpacity;
            vec4 result;
            if (uMode == 1) {
                result = vec4(base.rgb + overlay.rgb, clamp(base.a + overlay.a, 0.0, 1.0));
            } else {
                result = overlay + base * (1.0 - overlay.a);
            }
            fragColor = fxFromLinearPremul(result, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val LIGHTNING_SEGMENT = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform vec2 uP1;
        uniform vec2 uP2;
        uniform vec3 uColor;
        uniform float uBoltWidth;
        uniform float uGlow;
        uniform int uBranchCount;
        uniform float uSeed;
        uniform float uTime;
        uniform float uIntensity;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        float hashSegment(vec2 p) {
            p = fract(p * vec2(123.34, 456.21) + uSeed);
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float randomSignalSeg(float coordinate, float key) {
            float segment = floor(coordinate);
            float phase = fract(coordinate);
            float sampleA = hashSegment(vec2(key, segment));
            float sampleB = hashSegment(vec2(key, segment + 1.0));
            return mix(sampleA, sampleB, phase) - 0.5;
        }

        float spineDisp(float u, float timeVal) {
            float strikeEpoch = floor(timeVal * 7.0);
            float microEpoch = floor(timeVal * 28.0);
            float keyA = strikeEpoch * 19.31 + uSeed * 100.0;
            float keyB = strikeEpoch * 37.13 + uSeed * 100.0;
            float microKey = microEpoch * 13.43 + uSeed * 100.0;

            float taper = smoothstep(0.0, 0.08, u) * smoothstep(1.0, 0.92, u);

            float coarseKink = randomSignalSeg(u * 9.0, keyA) * 0.08;
            float stepKink = randomSignalSeg(u * 23.0, keyB) * 0.035;
            float fineStep = randomSignalSeg(u * 49.0, keyB + 41.0) * 0.015;
            float crackle = randomSignalSeg(u * 87.0, microKey) * 0.007;

            return (coarseKink + stepKink + fineStep + crackle) * taper;
        }

        void main() {
            vec2 dir = uP2 - uP1;
            float len = length(dir);
            if (len < 0.0001 || uIntensity <= 0.0001) {
                fragColor = vec4(0.0);
                return;
            }
            vec2 tangent = dir / len;
            vec2 normal = vec2(-tangent.y, tangent.x);

            vec2 toPixel = vUv - uP1;
            float u = dot(toPixel, tangent) / len;
            float perpDist = dot(toPixel, normal);

            float capStart = -u * len;
            float capEnd = (u - 1.0) * len;
            float longitudinalDist = max(capStart, capEnd);
            float axialFade = 1.0 - smoothstep(0.0, 0.02, longitudinalDist);
            if (axialFade <= 0.0) {
                fragColor = vec4(0.0);
                return;
            }

            float spine = spineDisp(clamp(u, 0.0, 1.0), uTime);
            float spineDist = abs(perpDist - spine);
            float pixelAa = max(fwidth(perpDist), 0.001);

            float widthFactor = max(uBoltWidth, 0.1);
            float core = (1.0 - smoothstep(pixelAa * 0.1 * widthFactor, pixelAa * 0.9 * widthFactor, spineDist)) * axialFade;
            float outline = (1.0 - smoothstep(pixelAa * 0.5 * widthFactor, pixelAa * 1.8 * widthFactor, spineDist)) * axialFade;
            float halo = exp(-spineDist / (pixelAa * 4.0 * widthFactor)) * axialFade;
            float wideGlow = exp(-spineDist / (0.04 * widthFactor)) * axialFade;

            float forkCore = 0.0;
            float forkOutline = 0.0;
            float forkHalo = 0.0;
            float strikeEpoch = floor(uTime * 7.0);
            int branchCount = clamp(uBranchCount, 0, 8);

            for (int b = 0; b < 8; b++) {
                if (b < branchCount) {
                    float bId = float(b);
                    float branchSeed = strikeEpoch * 13.0 + bId * 17.0 + uSeed * 50.0;
                    float startU = 0.15 + 0.70 * hashSegment(vec2(branchSeed, 3.0 + bId));
                    float branchLen = len * (0.15 + 0.25 * hashSegment(vec2(branchSeed + 7.0, 5.0 + bId)));
                    float side = hashSegment(vec2(branchSeed + 3.0, 8.0 + bId)) < 0.5 ? -1.0 : 1.0;

                    float branchOriginDisp = spineDisp(startU, uTime);
                    float branchAngle = 0.55 + 0.35 * hashSegment(vec2(branchSeed + 1.0, 11.0 + bId));
                    vec2 branchDir = normalize(tangent + normal * side * branchAngle);
                    vec2 branchNormal = vec2(-branchDir.y, branchDir.x);

                    vec2 branchOriginPos = uP1 + tangent * (startU * len) + normal * branchOriginDisp;
                    vec2 toBranchPixel = vUv - branchOriginPos;
                    float branchU = dot(toBranchPixel, branchDir);
                    float branchPerp = dot(toBranchPixel, branchNormal);

                    if (branchU >= 0.0 && branchU <= branchLen) {
                        float branchNormU = branchU / branchLen;
                        float branchJagged = randomSignalSeg(branchNormU * 24.0, branchSeed + 23.0) * 0.02 * smoothstep(0.0, 0.1, branchNormU);
                        float bDist = abs(branchPerp - branchJagged);
                        float bTaper = 1.0 - smoothstep(0.5, 1.0, branchNormU);

                        float bLine = (1.0 - smoothstep(pixelAa * 0.1 * widthFactor, pixelAa * 0.9 * widthFactor, bDist)) * bTaper;
                        float bEdge = (1.0 - smoothstep(pixelAa * 0.5 * widthFactor, pixelAa * 1.8 * widthFactor, bDist)) * bTaper;
                        float bLight = exp(-bDist / (pixelAa * 4.0 * widthFactor)) * bTaper;

                        forkCore = max(forkCore, bLine * 0.65);
                        forkOutline = max(forkOutline, bEdge * 0.70);
                        forkHalo = max(forkHalo, bLight * 0.75);
                    }
                }
            }

            float finalCore = max(core, forkCore);
            float finalOutline = max(outline, forkOutline);
            float finalHalo = max(halo, forkHalo);

            float totalBloom = (finalHalo * 0.4 + wideGlow * 0.6) * uIntensity * uGlow;
            float electric = clamp(finalCore * uIntensity * uGlow * 1.2, 0.0, 1.0);
            float outlineAlpha = clamp(finalOutline * uIntensity * uGlow * 0.8, 0.0, 1.0);
            float alpha = clamp(outlineAlpha + electric + totalBloom * 0.4, 0.0, 1.0);

            vec3 coreWhite = vec3(0.96, 0.98, 1.0);
            vec3 electricColor = mix(uColor, coreWhite, clamp(finalCore * 0.95 + 0.05, 0.0, 1.0));

            vec3 premultiplied = clamp(
                uColor * outlineAlpha + electricColor * electric + uColor * totalBloom * 0.4,
                vec3(0.0), vec3(alpha)
            );
            fragColor = fxFromLinearPremul(vec4(premultiplied, alpha), uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val SLOW_PHOSPHOR = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uPreviousPhosphor;
        uniform sampler2D uNewExcitation;
        uniform int uHasExcitation;
        uniform float uDecayRate;
        uniform float uBloom;
        uniform vec3 uPhosphorColor;
        uniform vec2 uTexelSize;
        uniform int uAlphaMode0;
        uniform int uAlphaMode1;
        uniform int uColorEncoding0;
        uniform int uColorEncoding1;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        void main() {
            vec4 prev = fxToLinearPremul(texture(uPreviousPhosphor, vUv), uAlphaMode0, uColorEncoding0);
            vec4 prevL = fxToLinearPremul(texture(uPreviousPhosphor, vUv - vec2(uTexelSize.x * 1.5, 0.0)), uAlphaMode0, uColorEncoding0);
            vec4 prevR = fxToLinearPremul(texture(uPreviousPhosphor, vUv + vec2(uTexelSize.x * 1.5, 0.0)), uAlphaMode0, uColorEncoding0);
            vec4 prevD = fxToLinearPremul(texture(uPreviousPhosphor, vUv - vec2(0.0, uTexelSize.y * 1.5)), uAlphaMode0, uColorEncoding0);
            vec4 prevU = fxToLinearPremul(texture(uPreviousPhosphor, vUv + vec2(0.0, uTexelSize.y * 1.5)), uAlphaMode0, uColorEncoding0);

            vec4 diffused = mix(prev, (prev * 0.5 + (prevL + prevR + prevD + prevU) * 0.125), clamp(uBloom, 0.0, 0.5));
            vec4 decayed = diffused * clamp(uDecayRate, 0.0, 0.999);
            decayed.rgb = mix(decayed.rgb, decayed.rgb * uPhosphorColor, 0.12);

            vec4 excitation = vec4(0.0);
            if (uHasExcitation == 1) {
                excitation = fxToLinearPremul(texture(uNewExcitation, vUv), uAlphaMode1, uColorEncoding1);
            }

            vec4 combined = max(decayed, excitation) + decayed * excitation * 0.25;
            combined.a = clamp(max(decayed.a, excitation.a), 0.0, 1.0);
            combined.rgb = clamp(combined.rgb, vec3(0.0), vec3(combined.a));

            fragColor = fxFromLinearPremul(combined, uOutputAlphaMode, uOutputColorEncoding);
        }
    """
}
