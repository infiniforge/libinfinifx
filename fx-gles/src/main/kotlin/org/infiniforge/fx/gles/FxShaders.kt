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

    const val HUE_SHIFT = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform float uTurns;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        vec3 rotateHue(vec3 rgb) {
            float value = max(rgb.r, max(rgb.g, rgb.b));
            float minimum = min(rgb.r, min(rgb.g, rgb.b));
            float chroma = value - minimum;
            if (chroma <= 0.000001) return rgb;

            float sector;
            if (value == rgb.r) sector = (rgb.g - rgb.b) / chroma;
            else if (value == rgb.g) sector = 2.0 + (rgb.b - rgb.r) / chroma;
            else sector = 4.0 + (rgb.r - rgb.g) / chroma;
            float hue = sector / 6.0 + uTurns;
            vec3 wheel = clamp(abs(fract(hue + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
            return minimum + chroma * wheel;
        }

        void main() {
            vec4 src = fxToLinearPremul(texture(uInput, fxMapUv(vUv, uUvRect0, uOrientation0)),
                                        uAlphaMode0, uColorEncoding0);
            if (src.a > 0.000001) {
                // Shift straight, display-referred RGB and re-premultiply in linear light.
                vec3 rgb = fxSrgbEncode(src.rgb / src.a);
                src.rgb = fxSrgbDecode(rotateHue(rgb)) * src.a;
            }
            fragColor = fxFromLinearPremul(src, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val CRT = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform vec2 uOutputSize;
        uniform float uMaskStrength;
        uniform float uMaskPitch;
        uniform int uMask;
        uniform int uOrientation;
        uniform int uBgrOrder;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        float periodicBandIntegral(float coordinate, float phase, float bandWidth, float period) {
            float cycle = floor((coordinate - phase) / period);
            float local = coordinate - phase - cycle * period;
            return cycle * bandWidth + clamp(local, 0.0, bandWidth);
        }
        float periodicBandCoverage(float coordinate, float phase, float bandWidth, float period, float footprint) {
            float width = max(footprint, 0.0001);
            float left = coordinate - width * 0.5;
            float right = coordinate + width * 0.5;
            float covered = periodicBandIntegral(right, phase, bandWidth, period)
                          - periodicBandIntegral(left, phase, bandWidth, period);
            return clamp(covered / width, 0.0, 1.0);
        }
        void main() {
            vec4 src = fxToLinearPremul(texture(uInput, fxMapUv(vUv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            vec2 pixel = vUv * uOutputSize;
            vec2 axes = uOrientation == 0 ? pixel : pixel.yx;
            float pitch = max(uMaskPitch, 1.0);
            vec2 maskCoord = axes / pitch;
            vec2 cell = floor(maskCoord);
            vec2 local = fract(maskCoord);
            vec3 phosphor;

            if (uMask == 2) {
                // Delta shadow masks use an alternating, triangular RGB phosphor lattice.
                const float rowSpacing = 0.8660254;
                float rowCoord = axes.y / (pitch * rowSpacing);
                float row = floor(rowCoord);
                float rowOffset = mod(row, 2.0) * 0.5;
                float dotColumnCoord = axes.x / pitch - rowOffset;
                float dotColumn = floor(dotColumnCoord);
                vec2 dotLocal = vec2(fract(dotColumnCoord), fract(rowCoord));
                float dotColor = mod(dotColumn + 2.0 * mod(row, 2.0), 3.0);
                vec3 dotEmitter = vec3(0.0);
                if (dotColor < 0.5) dotEmitter.r = 1.0;
                else if (dotColor < 1.5) dotEmitter.g = 1.0;
                else dotEmitter.b = 1.0;

                vec2 dotPosition = (dotLocal - vec2(0.5)) * vec2(1.0, rowSpacing) / 0.38;
                float dotRadius = length(dotPosition);
                float dotAa = clamp(fwidth(dotRadius), 0.0001, 0.18);
                float dotFill = 1.0 - smoothstep(1.0 - dotAa, 1.0 + dotAa, dotRadius);
                phosphor = mix(vec3(0.04), dotEmitter, dotFill);
            } else {
                float maskFootprint = fwidth(maskCoord.x);
                vec3 phosphorCoverage = vec3(
                    periodicBandCoverage(maskCoord.x, 0.0, 1.0, 3.0, maskFootprint),
                    periodicBandCoverage(maskCoord.x, 1.0, 1.0, 3.0, maskFootprint),
                    periodicBandCoverage(maskCoord.x, 2.0, 1.0, 3.0, maskFootprint)
                );

                if (uMask == 3) {
                    // Slot phosphors keep a fixed RGB order and use tall, staggered apertures.
                    const float slotPeriod = 2.4;
                    float slotGroup = floor(cell.x / 3.0);
                    float slotPhase = mod(slotGroup, 2.0) * 0.5;
                    float slotY = axes.y / (pitch * slotPeriod) + slotPhase;
                    float slotLocalY = fract(slotY);
                    vec2 slotPosition = vec2(
                        (local.x - 0.5) * pitch,
                        (slotLocalY - 0.5) * pitch * slotPeriod
                    );
                    vec2 slotHalfSize = vec2(0.42 * pitch, 0.96 * pitch);
                    float cornerRadius = 0.18 * pitch;
                    vec2 cornerDistance = abs(slotPosition) - (slotHalfSize - vec2(cornerRadius));
                    float slotDistance = length(max(cornerDistance, vec2(0.0)))
                                       + min(max(cornerDistance.x, cornerDistance.y), 0.0)
                                       - cornerRadius;
                    float slotAa = clamp(fwidth(slotDistance), 0.0001, 0.5);
                    float slotFill = 1.0 - smoothstep(-slotAa, slotAa, slotDistance);
                    phosphor = mix(vec3(0.04), phosphorCoverage, slotFill);
                } else {
                    phosphor = vec3(0.35) + phosphorCoverage * 0.65;
                    if (uMask == 0) phosphor = vec3(1.0);
                }
            }
            if (uBgrOrder != 0) phosphor = phosphor.bgr;
            phosphor = mix(vec3(1.0), phosphor, uMaskStrength);
            fragColor = fxFromLinearPremul(vec4(src.rgb * phosphor, src.a), uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val LCD = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform vec2 uLogicalSize;
        uniform vec2 uOutputSize;
        uniform vec3 uGrayscaleTint;
        uniform vec3 uGrayscaleDarkColor;
        uniform vec3 uGrayscaleLightColor;
        uniform int uMode;
        uniform int uGrayscaleBits;
        uniform int uColorBits;
        uniform int uSubpixelLayout;
        uniform float uPixelGap;
        uniform int uPixelGapTone;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        float quantizeSrgb(float value, int bits) {
            float levels = exp2(float(clamp(bits, 1, 8))) - 1.0;
            return floor(clamp(value, 0.0, 1.0) * levels + 0.5) / levels;
        }
        vec3 quantizeColor(vec3 linearColor, int bits) {
            vec3 encoded = fxSrgbEncode(linearColor);
            return fxSrgbDecode(vec3(
                quantizeSrgb(encoded.r, bits),
                quantizeSrgb(encoded.g, bits),
                quantizeSrgb(encoded.b, bits)
            ));
        }
        float periodicBandIntegral(float coordinate, float phase, float bandWidth, float period) {
            float cycle = floor((coordinate - phase) / period);
            float local = coordinate - phase - cycle * period;
            return cycle * bandWidth + clamp(local, 0.0, bandWidth);
        }
        float periodicBandCoverage(float coordinate, float phase, float bandWidth, float period, float footprint) {
            float width = max(footprint, 0.0001);
            float left = coordinate - width * 0.5;
            float right = coordinate + width * 0.5;
            float covered = periodicBandIntegral(right, phase, bandWidth, period)
                          - periodicBandIntegral(left, phase, bandWidth, period);
            return clamp(covered / width, 0.0, 1.0);
        }
        void main() {
            vec2 logicalSize = min(max(uLogicalSize, vec2(1.0)), max(uOutputSize, vec2(1.0)));
            vec2 logicalCoord = vUv * logicalSize;
            vec2 cell = floor(logicalCoord);
            vec2 sampleUv = (cell + vec2(0.5)) / logicalSize;
            vec4 src = fxToLinearPremul(texture(uInput, fxMapUv(sampleUv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            float alpha = src.a;
            vec3 straight = alpha > 0.000001 ? src.rgb / alpha : vec3(0.0);
            vec3 color;
            if (uMode == 0) {
                float luminance = dot(straight, vec3(0.2126, 0.7152, 0.0722));
                float encoded = fxSrgbEncode(vec3(luminance)).r;
                float quantized = quantizeSrgb(encoded, uGrayscaleBits);
                float gray = fxSrgbDecode(vec3(quantized)).r;
                color = mix(clamp(uGrayscaleDarkColor, vec3(0.0), vec3(1.0)),
                            clamp(uGrayscaleLightColor, vec3(0.0), vec3(1.0)), gray);
            } else {
                color = quantizeColor(straight, uColorBits);
            }

            float gap = clamp(uPixelGap, 0.0, 0.4);
            vec3 gapColor = uPixelGapTone == 1
                ? (uMode == 0 ? clamp(uGrayscaleLightColor, vec3(0.0), vec3(1.0)) : vec3(1.0))
                : (uMode == 0 ? clamp(uGrayscaleDarkColor, vec3(0.0), vec3(1.0)) : vec3(0.0));
            float activePixelWidth = 1.0 - gap;
            float pixelFillX = periodicBandCoverage(
                logicalCoord.x, gap * 0.5, activePixelWidth, 1.0, fwidth(logicalCoord.x));
            float pixelFillY = periodicBandCoverage(
                logicalCoord.y, gap * 0.5, activePixelWidth, 1.0, fwidth(logicalCoord.y));
            float pixelFill = pixelFillX * pixelFillY;

            if (uSubpixelLayout != 0) {
                bool vertical = uSubpixelLayout == 1 || uSubpixelLayout == 2;
                float position = (vertical ? logicalCoord.x : logicalCoord.y) * 3.0;
                float footprint = fwidth(position);
                float subpixelGap = gap * 0.15;
                float subpixelWidth = 1.0 - subpixelGap;
                bool reversed = uSubpixelLayout == 2 || uSubpixelLayout == 4;
                float redPhase = reversed ? 2.0 : 0.0;
                float greenPhase = 1.0;
                float bluePhase = reversed ? 0.0 : 2.0;
                vec3 subpixelCoverage = vec3(
                    periodicBandCoverage(position, redPhase + subpixelGap * 0.5, subpixelWidth, 3.0, footprint),
                    periodicBandCoverage(position, greenPhase + subpixelGap * 0.5, subpixelWidth, 3.0, footprint),
                    periodicBandCoverage(position, bluePhase + subpixelGap * 0.5, subpixelWidth, 3.0, footprint)
                );
                float coveredSubpixel = clamp(dot(subpixelCoverage, vec3(1.0)), 0.0, 1.0);
                color = color * subpixelCoverage + gapColor * (1.0 - coveredSubpixel);
            }
            color = mix(gapColor, color, pixelFill);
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
        uniform float uRotationSpeed;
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
            float zoom = max(0.15, uZoom * breathing + uAudioPulse * 0.20);
            float angle = uTime * uRotationSpeed;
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
        uniform float uIrregularity;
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
        float hash21(vec2 p) {
            vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }
        float valueNoise(vec2 p, out vec2 gradient) {
            vec2 cell = floor(p);
            vec2 local = fract(p);
            vec2 slope = 6.0 * local * (1.0 - local);
            local = local * local * (3.0 - 2.0 * local);
            float aa = hash21(cell);
            float ba = hash21(cell + vec2(1.0, 0.0));
            float ab = hash21(cell + vec2(0.0, 1.0));
            float bb = hash21(cell + vec2(1.0, 1.0));
            float bottom = mix(aa, ba, local.x);
            float top = mix(ab, bb, local.x);
            gradient = vec2(
                mix(ba - aa, bb - ab, local.y) * slope.x,
                (top - bottom) * slope.y
            );
            return mix(bottom, top, local.y);
        }
        vec2 waterGradient(vec2 p, float t) {
            vec2 warpXGradient;
            vec2 warpYGradient;
            float warpX = valueNoise(p * 2.2 + vec2(t * 0.11, 3.1), warpXGradient);
            float warpY = valueNoise(p * 2.7 + vec2(9.2, -t * 0.08), warpYGradient);
            warpXGradient *= 2.2;
            warpYGradient *= 2.7;
            float warpAmount = uIrregularity * (0.16 + 0.1 * uRoughness);
            vec2 q = p + (vec2(warpX, warpY) - 0.5) * warpAmount;

            vec2 k1 = vec2(1.0, 0.42);
            vec2 k2 = vec2(-0.36, 1.0);
            vec2 k3 = vec2(0.72, 0.91);
            float phase1 = dot(q, k1) * uScale + t * 0.73;
            float phase2 = dot(q, k2) * uScale * 0.83 - t * 0.51;
            float phase3 = dot(q, k3) * uScale * 0.62 + t * 0.37;
            vec2 broadGradient =
                0.48 * uScale * cos(phase1) * k1 +
                0.31 * uScale * 0.83 * cos(phase2) * k2 +
                0.21 * uScale * 0.62 * cos(phase3) * k3;

            vec2 chopK1 = vec2(1.0, 0.18);
            vec2 chopK2 = vec2(-0.24, 1.0);
            float chopPhase1 = dot(q, chopK1) * uScale * 2.7 + t * 1.31;
            float chopPhase2 = dot(q, chopK2) * uScale * 1.8 - t * 0.89;
            vec2 chopGradient = 0.55 * (
                uScale * 2.7 * cos(chopPhase1) * sin(chopPhase2) * chopK1 +
                uScale * 1.8 * sin(chopPhase1) * cos(chopPhase2) * chopK2
            );

            vec2 mediumNoiseGradient;
            vec2 fineNoiseGradient;
            valueNoise(q * uScale * 0.72 + vec2(4.7 + t * 0.12, 12.3 - t * 0.09), mediumNoiseGradient);
            valueNoise(q * uScale * 2.4 + vec2(-7.9 - t * 0.22, 3.6 + t * 0.17), fineNoiseGradient);
            vec2 irregularGradient = 0.48 * mediumNoiseGradient * uScale * 0.72
                                   + 0.28 * uRoughness * fineNoiseGradient * uScale * 2.4;
            vec2 gradientQ = broadGradient * (1.0 - 0.62 * uRoughness)
                           + chopGradient * uRoughness
                           + irregularGradient * uIrregularity;

            vec2 qX = vec2(1.0 + warpAmount * warpXGradient.x, warpAmount * warpXGradient.y);
            vec2 qY = vec2(warpAmount * warpYGradient.x, 1.0 + warpAmount * warpYGradient.y);
            return vec2(
                gradientQ.x * qX.x + gradientQ.y * qY.x,
                gradientQ.x * qX.y + gradientQ.y * qY.y
            );
        }
        void main() {
            vec2 inputSize = max(uInputSize, vec2(1.0));
            float aspect = inputSize.y / inputSize.x;
            vec2 p = vec2(vUv.x, vUv.y * aspect);
            vec2 gradient = waterGradient(p, uTime);
            gradient.y *= aspect;
            float audioScale = 1.0 + clamp(uAudio, 0.0, 1.0);
            vec2 offset = gradient * uDepth * uDistortion * audioScale * 0.12;
            float offsetLength = length(offset);
            float maxOffset = uDistortion * audioScale;
            if (offsetLength > maxOffset && offsetLength > 0.0) offset *= maxOffset / offsetLength;
            vec2 uv = clamp(vUv + offset, vec2(0.001), vec2(0.999));
            vec4 color = fxToLinearPremul(texture(uInput, fxMapUv(uv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            if (uCaustics == 1) {
                float glint = pow(clamp(abs(gradient.x * gradient.y) * 0.025, 0.0, 1.0), 2.0)
                            * 0.08 * uDepth * clamp(uDistortion / 0.035, 0.0, 1.0);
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
        uniform float uBuoyancy;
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
            float vy = clamp((advected.b * 2.0 - 1.0) * 0.99 + temperature * uDt * uBuoyancy, -0.02, 0.16);
            fragColor = vec4(clamp(temperature, 0.0, 1.0), vx * 0.5 + 0.5, vy * 0.5 + 0.5, clamp(temperature, 0.0, 1.0));
        }
    """

    const val FIRE_STEP = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uField;
        uniform vec2 uFieldSize;
        uniform float uDt;
        uniform float uCooling;
        uniform float uEnergy;
        uniform float uBurst;
        uniform float uTurbulence;
        uniform float uBuoyancy;
        uniform float uSeed;
        uniform float uTime;
        uniform float uSubstep;
        out vec4 fragColor;
        float hash(vec2 p) {
            p = fract(p * vec2(123.34, 456.21) + uSeed);
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }
        void main() {
            vec2 texel = 1.0 / max(uFieldSize, vec2(1.0));
            float tick = floor(uTime * 60.0) + uSubstep;
            float cellX = floor(vUv.x * uFieldSize.x);
            float cellY = floor(vUv.y * uFieldSize.y);

            float sway = sin(uTime * 1.7 + vUv.y * 7.0 + uSeed) * 0.55
                       + sin(uTime * 0.9 - vUv.x * 11.0) * 0.25;
            float jitter = hash(vec2(cellX + tick, cellY - tick * 0.37)) - 0.5;
            float lateralDrift = (sway + jitter * 1.6) * uTurbulence * texel.x * 2.0;
            float riseCells = clamp(1.0 + uBuoyancy * 3.0, 1.0, 3.0);
            vec2 below = vUv - vec2(lateralDrift, texel.y * riseCells);

            float center = texture(uField, clamp(below, vec2(0.0), vec2(1.0))).r;
            float left = texture(uField, clamp(below - vec2(texel.x, 0.0), vec2(0.0), vec2(1.0))).r;
            float right = texture(uField, clamp(below + vec2(texel.x, 0.0), vec2(0.0), vec2(1.0))).r;
            float deeper = texture(uField, clamp(below - vec2(0.0, texel.y * riseCells), vec2(0.0), vec2(1.0))).r;
            float heat = center * 0.38 + (left + right) * 0.22 + deeper * 0.18;

            float coolingNoise = hash(vec2(cellX - tick * 0.61, cellY + tick));
            float cooling = uCooling * uDt * mix(0.25, 1.05, coolingNoise);
            heat = max(0.0, heat - cooling + jitter * uTurbulence * 0.025);

            float sourceMask = step(vUv.y, texel.y * 1.5);
            float sourceNoise = hash(vec2(cellX, tick * 1.31));
            float source = mix(0.38, 1.0, sourceNoise) * clamp(0.72 + uEnergy * 0.5, 0.0, 1.0);
            float onsetX = hash(vec2(tick, uSeed * 19.0));
            float onsetJet = uBurst * exp(-pow((vUv.x - onsetX) * 8.0, 2.0));
            heat = max(heat, sourceMask * max(source, onsetJet));
            fragColor = vec4(clamp(heat, 0.0, 1.0), 0.5, 0.5, 1.0);
        }
    """

    const val HEAT_RIPPLE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform sampler2D uField;
        uniform vec2 uFieldSize;
        uniform vec2 uOutputSize;
        uniform float uRefraction;
        uniform float uTurbulence;
        uniform float uTime;
        uniform int uAlphaMode0;
        uniform int uColorEncoding0;
        uniform vec4 uUvRect0;
        uniform int uOrientation0;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        float heatHash(vec2 p) {
            vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }
        float heatNoise(vec2 p, out vec2 gradient) {
            vec2 cell = floor(p);
            vec2 local = fract(p);
            vec2 slope = 6.0 * local * (1.0 - local);
            local = local * local * (3.0 - 2.0 * local);
            float aa = heatHash(cell);
            float ba = heatHash(cell + vec2(1.0, 0.0));
            float ab = heatHash(cell + vec2(0.0, 1.0));
            float bb = heatHash(cell + vec2(1.0, 1.0));
            float bottom = mix(aa, ba, local.x);
            float top = mix(ab, bb, local.x);
            gradient = vec2(
                mix(ba - aa, bb - ab, local.y) * slope.x,
                (top - bottom) * slope.y
            );
            return mix(bottom, top, local.y);
        }
        vec2 heatShimmerGradient(vec2 p, float time) {
            vec2 warpXGradient;
            vec2 warpYGradient;
            float warpX = heatNoise(p * vec2(2.4, 1.6) + vec2(time * 0.13, 4.7), warpXGradient);
            float warpY = heatNoise(p * vec2(1.7, 2.1) + vec2(8.2, -time * 0.11), warpYGradient);
            warpXGradient *= vec2(2.4, 1.6);
            warpYGradient *= vec2(1.7, 2.1);
            float warpAmount = 0.22 + 0.28 * uTurbulence;
            vec2 q = p + (vec2(warpX, warpY) - 0.5) * warpAmount;

            vec2 broadGradient;
            vec2 fineGradient;
            heatNoise(q * vec2(8.0, 4.2) + vec2(3.4, -time * 1.25), broadGradient);
            heatNoise(q * vec2(17.0, 9.0) + vec2(-11.2, time * 2.0), fineGradient);
            broadGradient *= vec2(8.0, 4.2);
            fineGradient *= vec2(17.0, 9.0);
            vec2 gradientQ = broadGradient * 0.72 + fineGradient * (0.28 * uTurbulence);
            vec2 qX = vec2(1.0 + warpAmount * warpXGradient.x, warpAmount * warpXGradient.y);
            vec2 qY = vec2(warpAmount * warpYGradient.x, 1.0 + warpAmount * warpYGradient.y);
            return vec2(
                gradientQ.x * qX.x + gradientQ.y * qY.x,
                gradientQ.x * qX.y + gradientQ.y * qY.y
            );
        }
        void main() {
            vec2 e = 1.0 / max(uFieldSize, vec2(1.0));
            float l = texture(uField, vUv - vec2(e.x, 0.0)).r;
            float r = texture(uField, vUv + vec2(e.x, 0.0)).r;
            float d = texture(uField, vUv - vec2(0.0, e.y)).r;
            float u = texture(uField, vUv + vec2(0.0, e.y)).r;
            float temperature = texture(uField, vUv).r;
            vec2 heatGradient = vec2(r - l, u - d) * uFieldSize * 0.5;
            float aspect = max(uOutputSize.y, 1.0) / max(uOutputSize.x, 1.0);
            vec2 p = vec2(vUv.x, vUv.y * aspect);
            vec2 shimmerGradient = heatShimmerGradient(p, uTime);
            shimmerGradient.y *= aspect;

            float bottomPlume = 1.0 - smoothstep(0.12, 0.92, vUv.y);
            float simulatedHeat = smoothstep(0.004, 0.09, temperature);
            float heatCoverage = clamp(0.24 + bottomPlume * 0.48 + simulatedHeat * 0.55, 0.0, 1.0);
            float turbulence = 0.35 + 0.65 * uTurbulence;
            vec2 gradient = (shimmerGradient * 0.78 + heatGradient * 0.22)
                          * heatCoverage * turbulence;
            gradient.y *= 0.42;
            vec2 offset = gradient * uRefraction * 0.12;
            float offsetLength = length(offset);
            if (offsetLength > uRefraction && offsetLength > 0.0) offset *= uRefraction / offsetLength;
            vec2 uv = clamp(vUv + offset, vec2(0.001), vec2(0.999));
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
            float heat = texture(uField, vUv).r;
            float h = clamp(heat * uIntensity, 0.0, 1.2);
            float alpha = smoothstep(0.025, 0.24, h) * clamp(h * 1.85, 0.0, 1.0);
            vec3 color = mix(vec3(0.055, 0.001, 0.0), vec3(0.72, 0.018, 0.001), smoothstep(0.015, 0.22, h));
            color = mix(color, vec3(1.0, 0.11, 0.003), smoothstep(0.18, 0.48, h));
            color = mix(color, vec3(1.0, 0.66, 0.11), smoothstep(0.48, 0.78, h));
            color = mix(color, vec3(1.0, 0.96, 0.72), smoothstep(0.82, 1.05, h) * 0.72);
            vec4 linear = vec4(fxSrgbDecode(color) * alpha, alpha);
            fragColor = fxFromLinearPremul(linear, uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val TEXT_SCROLLER = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uMain;
        uniform sampler2D uLabel;
        uniform vec2 uMainSize;
        uniform vec2 uLabelFraction;
        uniform vec2 uOutputSize;
        uniform float uAngle;
        uniform float uScrollOffset;
        uniform int uLabelVisible;
        uniform int uAlphaMode0;
        uniform int uAlphaMode1;
        uniform int uColorEncoding0;
        uniform int uColorEncoding1;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;
        void main() {
            vec2 centeredPixels = (vUv - vec2(0.5)) * uOutputSize;
            float angle = radians(uAngle);
            float c = cos(angle);
            float s = sin(angle);
            vec2 rotated = vec2(c * centeredPixels.x - s * centeredPixels.y,
                                s * centeredPixels.x + c * centeredPixels.y);
            float textX = rotated.x + uOutputSize.x * 0.5 + uScrollOffset;
            float textY = rotated.y + uMainSize.y * 0.5;
            vec4 mainColor = vec4(0.0);
            if (textY >= 0.0 && textY <= uMainSize.y) {
                vec2 mainUv = vec2(fract(textX / uMainSize.x), 1.0 - textY / uMainSize.y);
                mainColor = fxToLinearPremul(texture(uMain, mainUv), uAlphaMode0, uColorEncoding0);
            }
            if (uLabelVisible == 1 && all(greaterThan(uLabelFraction, vec2(0.0)))) {
                vec2 labelUv = (vUv - vec2(0.5, 0.89)) / uLabelFraction + vec2(0.5);
                labelUv.y = 1.0 - labelUv.y;
                if (all(greaterThanEqual(labelUv, vec2(0.0))) && all(lessThanEqual(labelUv, vec2(1.0)))) {
                    vec4 labelColor = fxToLinearPremul(texture(uLabel, labelUv), uAlphaMode1, uColorEncoding1);
                    mainColor = labelColor + mainColor * (1.0 - labelColor.a);
                }
            }
            fragColor = fxFromLinearPremul(mainColor, uOutputAlphaMode, uOutputColorEncoding);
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

    const val OSCILLOSCOPE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform float uWaveform[128];
        uniform int uWaveformCount;
        uniform vec2 uOutputSize;
        uniform vec3 uColor;
        uniform float uTime;
        uniform float uAmplitude;
        uniform float uLineWidth;
        uniform float uGlow;
        uniform float uIdleFrequency;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        float waveformAt(int index) {
            if (uWaveformCount > 0) {
                int lastIndex = clamp(uWaveformCount - 1, 0, 127);
                return uWaveform[clamp(index, 0, lastIndex)];
            }
            float phase = float(index) / 127.0 * uIdleFrequency * 6.2831853 + uTime * 2.4;
            return 0.16 * sin(phase) + 0.04 * sin(phase * 2.3 + 0.7);
        }

        void main() {
            int sampleCount = uWaveformCount > 0 ? max(uWaveformCount, 2) : 128;
            float samplePosition = clamp(vUv.x, 0.0, 1.0) * float(sampleCount - 1);
            int first = clamp(int(floor(samplePosition)), 0, sampleCount - 2);
            int second = first + 1;
            float firstY = waveformAt(first);
            float secondY = waveformAt(second);
            vec2 a = vec2(float(first) / float(sampleCount - 1), 0.5 + firstY * uAmplitude * 0.5) * uOutputSize;
            vec2 b = vec2(float(second) / float(sampleCount - 1), 0.5 + secondY * uAmplitude * 0.5) * uOutputSize;
            vec2 segment = b - a;
            vec2 point = vUv * uOutputSize;
            float t = clamp(dot(point - a, segment) / max(dot(segment, segment), 0.0001), 0.0, 1.0);
            float distanceToLine = length(point - (a + segment * t));
            float aa = max(fwidth(distanceToLine), 0.5);
            float halfWidth = max(uLineWidth * 0.5, 0.25);
            float core = 1.0 - smoothstep(halfWidth - aa, halfWidth + aa, distanceToLine);
            float halo = exp(-distanceToLine / max(uLineWidth * 3.0, 1.0)) * uGlow * 0.2;
            float alpha = clamp(core + halo, 0.0, 1.0);
            fragColor = fxFromLinearPremul(vec4(uColor * alpha, alpha), uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val PARAMETRIC_CURVE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform vec2 uOutputSize;
        uniform vec3 uColor;
        uniform float uTime;
        uniform float uLowEnergy;
        uniform float uMidEnergy;
        uniform float uHighEnergy;
        uniform float uRadius;
        uniform float uAmplitude;
        uniform float uSpeed;
        uniform float uAudioGain;
        uniform float uLineWidth;
        uniform float uGlow;
        uniform int uLobes;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        void main() {
            float aspect = uOutputSize.x / max(uOutputSize.y, 1.0);
            vec2 point = (vUv - 0.5) * 2.0;
            point.x *= aspect;
            float radius = length(point);
            float angle = atan(point.y, point.x);
            float audio = clamp((uLowEnergy * 0.55 + uMidEnergy * 0.3 + uHighEnergy * 0.15) * uAudioGain, 0.0, 1.0);
            float phase = uTime * uSpeed;
            float lobes = float(uLobes);
            float shape = 0.58 * sin(lobes * angle + phase)
                        + 0.27 * sin((lobes + 2.0) * angle - phase * 0.71 + uMidEnergy)
                        + 0.15 * sin((lobes + 5.0) * angle + phase * 0.43 + uHighEnergy * 2.0);
            float curveRadius = uRadius + uAmplitude * (0.35 + audio) * shape;
            float distanceToCurve = abs(radius - curveRadius) * uOutputSize.y * 0.5;
            float aa = max(fwidth(distanceToCurve), 0.5);
            float halfWidth = max(uLineWidth * 0.5, 0.25);
            float core = 1.0 - smoothstep(halfWidth - aa, halfWidth + aa, distanceToCurve);
            float halo = exp(-distanceToCurve / max(uLineWidth * 3.0, 1.0)) * uGlow * 0.2;
            float alpha = clamp((core + halo) * (0.7 + audio * 0.3), 0.0, 1.0);
            fragColor = fxFromLinearPremul(vec4(uColor * alpha, alpha), uOutputAlphaMode, uOutputColorEncoding);
        }
    """

    const val PLASMA = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform float uTime;
        uniform float uScale;
        uniform float uSpeed;
        uniform float uAudio;
        uniform float uAudioGain;
        uniform float uOpacity;
        uniform int uPalette;
        uniform int uOutputAlphaMode;
        uniform int uOutputColorEncoding;
        out vec4 fragColor;

        void main() {
            vec2 point = (vUv - 0.5) * 2.0;
            float audio = clamp(uAudio * uAudioGain, 0.0, 1.0);
            float time = uTime * uSpeed * (1.0 + audio * 0.45);
            float field = 0.25 * (
                sin(point.x * uScale * 3.0 + time)
                + sin(point.y * uScale * 3.0 - time * 1.27)
                + sin((point.x + point.y) * uScale * 1.65 + time * 0.73)
                + sin(length(point) * uScale * 4.0 - time * 1.11)
            );
            float value = clamp(0.5 + field * 0.5, 0.0, 1.0);
            vec3 color;
            if (uPalette == 1) {
                color = vec3(value, value * value * 0.58, value * value * value * 0.18);
            } else if (uPalette == 2) {
                color = vec3(0.08 + value * 0.22, 0.18 + value * 0.48, 0.32 + value * 0.68);
            } else {
                color = 0.5 + 0.5 * cos(6.2831853 * (field + vec3(0.0, 0.3333333, 0.6666667)));
            }
            float alpha = clamp(uOpacity, 0.0, 1.0);
            fragColor = fxFromLinearPremul(vec4(color * alpha, alpha), uOutputAlphaMode, uOutputColorEncoding);
        }
    """

}
