#version 300 es
precision highp float;
precision highp int;
in vec2 uv;
out vec4 pixel;
uniform highp sampler2D imageTex;
uniform bool topDown, peak, falseColor, isHlg;
uniform float threshold, phase, peakThreshold;
uniform vec3 peakColor;
const vec3 luma = vec3(0.2126, 0.7152, 0.0722);
const vec3 luma2020 = vec3(0.2627, 0.6780, 0.0593);
float y(vec2 p) { return dot(texture(imageTex, p).rgb, luma); }

float hlgInvOetf(float e) {
    const float a = 0.17883277;
    const float b = 0.28466892;
    const float c = 0.55991073;
    return e <= 0.5 ? (e * e) / 3.0 : (exp((e - c) / a) + b) / 12.0;
}

float rec709Oetf(float v) {
    v = clamp(v, 0.0, 1.0);
    return v < 0.018 ? 4.5 * v : 1.099 * pow(v, 0.45) - 0.099;
}

float displayLuma(vec3 rgb) {
    if (!isHlg) return dot(rgb, luma);
    vec3 lin = vec3(hlgInvOetf(rgb.r), hlgInvOetf(rgb.g), hlgInvOetf(rgb.b));
    vec3 lin709 = vec3(
        1.6605 * lin.r - 0.5876 * lin.g - 0.0728 * lin.b,
       -0.1246 * lin.r + 1.1329 * lin.g - 0.0083 * lin.b,
       -0.0182 * lin.r - 0.1006 * lin.g + 1.1187 * lin.b
    );
    vec3 rec = vec3(rec709Oetf(lin709.r), rec709Oetf(lin709.g), rec709Oetf(lin709.b));
    return clamp(dot(rec, luma), 0.0, 1.0);
}

vec3 ireFalseColor(float l) {
    if (l < 0.05) return vec3(0.48, 0.08, 0.72);
    if (l < 0.15) return vec3(0.08, 0.28, 0.92);
    if (l < 0.38) return vec3(0.05, 0.65, 0.78);
    if (l < 0.48) return vec3(0.15, 0.78, 0.28);
    if (l < 0.68) return vec3(l);
    if (l < 0.78) return vec3(0.96, 0.48, 0.68);
    if (l < 0.92) return vec3(0.98, 0.85, 0.12);
    return vec3(1.0, 0.12, 0.12);
}

void main() {
    vec2 p = topDown ? vec2(uv.x, 1.0 - uv.y) : uv;
    vec3 rgb = texture(imageTex, p).rgb;
    float evalY = displayLuma(rgb);
    if (falseColor) {
        rgb = ireFalseColor(evalY);
    }
    if (peak) {
        vec2 dx = dFdx(p), dy = dFdy(p);
        float tl = y(p-dx+dy), tc = y(p+dy), tr = y(p+dx+dy);
        float ml = y(p-dx), mr = y(p+dx);
        float bl = y(p-dx-dy), bc = y(p-dy), br = y(p+dx-dy);
        float gx = tr + 2.0*mr + br - tl - 2.0*ml - bl;
        float gy = tl + 2.0*tc + tr - bl - 2.0*bc - br;
        if (gx*gx + gy*gy >= peakThreshold) {
            pixel = vec4(peakColor, 1.0);
            return;
        }
    }
    if (!falseColor && evalY >= threshold) {
        float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / 20.0 - phase));
        rgb = mix(rgb, vec3(stripe), 0.82);
    }
    pixel = vec4(rgb, 1.0);
}
