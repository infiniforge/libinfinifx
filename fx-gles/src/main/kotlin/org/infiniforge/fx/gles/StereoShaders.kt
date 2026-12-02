package org.infiniforge.fx.gles

/** Original GLES stereo conversion/correspondence shaders. No external shader assets. */
internal object StereoShaders {
    const val STEREO_NORMALIZE = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uInput;
        uniform int uAlphaMode0, uColorEncoding0, uOrientation0;
        uniform int uOutputAlphaMode, uOutputColorEncoding;
        uniform vec4 uUvRect0;
        uniform int uLayout, uEye, uHasLens;
        uniform vec2 uEyeSize, uLensCenter;
        uniform vec3 uLens;
        uniform vec3 uMask;
        out vec4 fragColor;
        vec2 inverseLens(vec2 uv) {
            vec2 delta = uv - uLensCenter;
            float radius = length(delta);
            if (radius < 0.000001) return uv;
            float lo = 0.0, hi = radius / uLens.z;
            for (int i = 0; i < 16; ++i) {
                float r = (lo + hi) * 0.5, r2 = r*r;
                float mapped = r * uLens.z * (1.0 + uLens.x*r2 + uLens.y*r2*r2);
                if (mapped < radius) lo = r; else hi = r;
            }
            return uLensCenter + delta * ((lo + hi) * 0.5 / radius);
        }
        void main() {
            vec2 uv = uHasLens == 1 ? inverseLens(vUv) : vUv;
            if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
                fragColor = fxFromLinearPremul(vec4(0.0), uOutputAlphaMode, uOutputColorEncoding); return;
            }
            uv = clamp(uv, 0.5 / uEyeSize, 1.0 - 0.5 / uEyeSize);
            if (uLayout == 1 || uLayout == 2) {
                int slot = uLayout == 2 ? 1 - uEye : uEye;
                uv.x = (uv.x + float(slot)) * 0.5;
            }
            vec4 c = fxToLinearPremul(texture(uInput, fxMapUv(uv, uUvRect0, uOrientation0)), uAlphaMode0, uColorEncoding0);
            if (uLayout == 3) {
                vec3 weights = vec3(0.2126, 0.7152, 0.0722) * uMask;
                float grey = dot(c.rgb, weights) / dot(vec3(1.0), weights);
                c.rgb = vec3(grey);
            }
            fragColor = fxFromLinearPremul(c, uOutputAlphaMode, uOutputColorEncoding);
        }
    """
    const val STEREO_OUTPUT = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uLeft, uRight;
        uniform int uAlphaMode0, uColorEncoding0, uAlphaMode1, uColorEncoding1;
        uniform int uOutputAlphaMode, uOutputColorEncoding, uMode;
        uniform vec2 uFit, uLensCenterLeft, uLensCenterRight;
        uniform vec3 uLensLeft, uLensRight, uLeftMask, uRightMask;
        out vec4 fragColor;
        vec2 lens(vec2 uv, int eye) {
            vec2 center = eye == 0 ? uLensCenterLeft : uLensCenterRight;
            vec3 coefficients = eye == 0 ? uLensLeft : uLensRight;
            vec2 delta = uv - center;
            float r2 = dot(delta, delta);
            return center + delta * coefficients.z * (1.0 + coefficients.x*r2 + coefficients.y*r2*r2);
        }
        vec4 eyeColor(vec2 uv, int eye) {
            if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return vec4(0.0);
            if (eye == 0) return fxToLinearPremul(texture(uLeft, uv), uAlphaMode0, uColorEncoding0);
            return fxToLinearPremul(texture(uRight, uv), uAlphaMode1, uColorEncoding1);
        }
        void main() {
            vec2 uv = vUv;
            int eye = uMode == 1 ? 1 : 0;
            if (uMode >= 3) {
                eye = uv.x < 0.5 ? 0 : 1;
                uv.x = fract(uv.x * 2.0);
                if (uMode == 4) eye = 1 - eye;
                if (uMode == 5) uv = lens(uv, eye);
            }
            uv = (uv - 0.5) / uFit + 0.5;
            vec4 color;
            if (uMode == 2) {
                vec4 l = eyeColor(uv, 0), r = eyeColor(uv, 1);
                color = vec4(l.rgb*uLeftMask + r.rgb*uRightMask, max(l.a, r.a));
            } else color = eyeColor(uv, eye);
            fragColor = fxFromLinearPremul(color, uOutputAlphaMode, uOutputColorEncoding);
        }
    """
    const val STEREO_DISPARITY = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uLeft, uRight;
        uniform int uAlphaMode0, uColorEncoding0, uAlphaMode1, uColorEncoding1, uRadius;
        uniform vec2 uDepthTexel;
        out vec4 fragColor;
        vec4 eyeColor(vec2 uv, int eye) {
            if (eye == 0) return fxToLinearPremul(texture(uLeft, uv), uAlphaMode0, uColorEncoding0);
            return fxToLinearPremul(texture(uRight, uv), uAlphaMode1, uColorEncoding1);
        }
        float luma(vec4 c) { return c.a > 0.0001 ? dot(c.rgb / c.a, vec3(0.2126,0.7152,0.0722)) : 0.0; }
        vec2 matchEye(int eye) {
            if (eyeColor(vUv, eye).a < 0.01) return vec2(128.0/255.0, 0.0);
            float best = 10000.0, bestDifference = 10000.0, bestDisparity = 0.0;
            for (int d = -32; d <= 32; ++d) {
                if (abs(d) > uRadius) continue;
                vec2 other = vUv - vec2(float(d)*uDepthTexel.x, 0.0);
                if (other.x < 0.0 || other.x > 1.0 || eyeColor(other, 1-eye).a < 0.01) continue;
                float difference = 0.0;
                for (int tap = 0; tap < 5; ++tap) {
                    vec2 offset = vec2(0.0);
                    if (tap == 1) offset.x = uDepthTexel.x;
                    if (tap == 2) offset.x = -uDepthTexel.x;
                    if (tap == 3) offset.y = uDepthTexel.y;
                    if (tap == 4) offset.y = -uDepthTexel.y;
                    difference += abs(luma(eyeColor(clamp(vUv+offset,0.0,1.0),eye)) - luma(eyeColor(clamp(other+offset,0.0,1.0),1-eye)));
                }
                difference /= 5.0;
                float cost = difference + abs(float(d))*0.0001;
                if (cost < best) { best = cost; bestDifference = difference; bestDisparity = float(d); }
            }
            float encoded = (128.0 + 127.0*bestDisparity/float(uRadius))/255.0;
            return vec2(encoded, clamp(1.0-bestDifference*5.0, 0.0, 1.0));
        }
        void main() {
            vec2 l = matchEye(0), r = matchEye(1);
            // Data texture: signed disparities R/G, confidence B/A. Never color-encode it.
            fragColor = vec4(l.x, r.x, l.y, r.y);
        }
    """
    const val STEREO_VIEWPOINT = """
        #version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uLeft, uRight, uDepth;
        uniform int uAlphaMode0, uColorEncoding0, uAlphaMode1, uColorEncoding1;
        uniform int uOutputAlphaMode, uOutputColorEncoding;
        uniform vec2 uFit;
        uniform float uPosition, uRangeUv;
        out vec4 fragColor;
        vec4 eyeColor(vec2 uv, int eye) {
            if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return vec4(0.0);
            if (eye == 0) return fxToLinearPremul(texture(uLeft, uv), uAlphaMode0, uColorEncoding0);
            return fxToLinearPremul(texture(uRight, uv), uAlphaMode1, uColorEncoding1);
        }
        vec2 warp(vec2 p, int eye, float amount) {
            vec2 q = p;
            for (int i = 0; i < 4; ++i) {
                vec4 depth = texture(uDepth, clamp(q, 0.0, 1.0));
                float encoded = eye == 0 ? depth.r : depth.g;
                float disparity = (encoded*255.0-128.0)/127.0*uRangeUv;
                q.x = p.x + amount*disparity;
            }
            return q;
        }
        void main() {
            vec2 p = (vUv-0.5)/uFit+0.5;
            vec4 color;
            if (any(lessThan(p, vec2(0.0))) || any(greaterThan(p, vec2(1.0)))) color = vec4(0.0);
            else if (uPosition <= 0.0) color = eyeColor(p, 0);
            else if (uPosition >= 1.0) color = eyeColor(p, 1);
            else {
                vec2 l = warp(p, 0, uPosition), r = warp(p, 1, 1.0-uPosition);
                vec4 lc = eyeColor(l, 0), rc = eyeColor(r, 1);
                float lw = (1.0-uPosition)*texture(uDepth,clamp(l,0.0,1.0)).b*lc.a;
                float rw = uPosition*texture(uDepth,clamp(r,0.0,1.0)).a*rc.a;
                if (lw+rw < 0.001) color = eyeColor(p, uPosition < 0.5 ? 0 : 1);
                else color = (lc*lw+rc*rw)/(lw+rw);
            }
            fragColor = fxFromLinearPremul(color, uOutputAlphaMode, uOutputColorEncoding);
        }
    """
}
