#version 300 es
#ifndef BAYER
#extension GL_OES_EGL_image_external_essl3 : require
#endif
precision highp float;
precision highp int;
in vec2 uv;
out vec4 pixel;
uniform highp sampler3D lut;
uniform vec3 domainMin, domainMax;
uniform bool useLut;
uniform mat3 gamut;
uniform int transfer;
uniform bool gradeProbe;

#ifdef BAYER
uniform highp usampler2D rawInput;
uniform highp sampler2D shading;
uniform ivec2 redSite;
uniform vec4 black, gains;
uniform float white, postRawGain;
uniform mat3 cameraToLinear;

uniform bool cellPreview, photoPreview;

float sampleRaw(ivec2 p) {
    return float(texelFetch(rawInput, p, 0).r);
}

float site(ivec2 p, int parity, vec4 scale) {
    return max(0.0, sampleRaw(p) - black[parity]) * scale[parity];
}

vec3 develop(vec3 rgb, vec4 gain) {
    // Estimate saturation in sensor coordinates, before white balance and lens
    // shading. Once both green and a second channel reach the sensor ceiling,
    // the color matrix would otherwise turn a clipped neutral into magenta.
    vec3 ceiling = vec3(gain.r, 0.5 * (gain.g + gain.b), gain.a);
    vec3 level = rgb / max(ceiling, vec3(1e-5));
    float clipped = smoothstep(0.90, 1.0, min(level.g, max(level.r, level.b)));
    vec3 linear = cameraToLinear * rgb;
    linear = mix(linear, vec3(max(rgb.g, 0.0)), clipped);
    if (transfer == 0) {
        // SDR development. A normalized shoulder maps 10% sensor gray to
        // 18% display-linear gray, keeping black and diffuse white fixed.
        // One scale for RGB preserves hue. Scene-referred Log and HLG bypass it.
        linear *= postRawGain;
        float y = clamp(dot(linear, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
        const float videoSlope = (0.18 * 0.90) / (0.10 * 0.82);
        // Photo viewfinder only. Lift 4% gray to 18%, tapering the extra
        // gain out near black to avoid magnifying the noise floor.
        const float photoSlope = (0.18 * 0.96) / (0.04 * 0.82);
        float slope = photoPreview ? mix(videoSlope, photoSlope, smoothstep(0.002, 0.035, y)) : videoSlope;
        linear *= slope / (1.0 + (slope - 1.0) * y);
    }
    return linear;
}

vec3 linearSource() {
    ivec2 size = textureSize(rawInput, 0);
    ivec2 p = ivec2(vec2(uv.x, 1.0 - uv.y) * vec2(size));
    // Evaluate the slow-varying bilinear gain field once per 5x5 footprint.
    vec2 grid = vec2(textureSize(shading, 0));
    vec2 coord = (vec2(p) / vec2(size - 1) * (grid - 1.0) + 0.5) / grid;
    vec4 gain = texture(shading, coord) * gains;
    vec4 phaseGain = redSite.x == 0 ? gain : gain.grab;
    if (redSite.y == 1) phaseGain = redSite.x == 0 ? gain.garb : gain.agbr;
    vec4 scale = phaseGain / max(white - black, vec4(1.0));
    if (cellPreview) {
        ivec2 cell = min(p & ~ivec2(1), (size - 2) & ~ivec2(1));
        vec4 samples = vec4(site(cell, 0, scale), site(cell + ivec2(1,0), 1, scale),
                            site(cell + ivec2(0,1), 2, scale), site(cell + ivec2(1,1), 3, scale));
        int red = redSite.x + 2 * redSite.y;
        return develop(vec3(samples[red], 0.5 * (samples[red ^ 1] + samples[red ^ 2]),
                            samples[red ^ 3]), gain);
    }
    // Mirror each axis once. Reflection preserves parity, so sites one step away
    // always flip the corresponding bit, including at the sensor boundary.
    ivec2 end = size - 1;
    p = end - abs(end - abs(p));
    ivec2 lo = abs(p - 1);
    ivec2 hi = end - abs(end - (p + 1));
    ivec2 lo2 = abs(p - 2);
    ivec2 hi2 = end - abs(end - (p + 2));
    // Permute once into center, horizontal, vertical, diagonal order.
    // All taps in a group share calibration. Clamp before summing to
    // preserve the per-site black floor in the Malvar-He-Cutler filter.
    vec4 floorDN = black;
    if ((p.x & 1) != 0) { floorDN = floorDN.yxwz; scale = scale.yxwz; }
    if ((p.y & 1) != 0) { floorDN = floorDN.zwxy; scale = scale.zwxy; }
    float c = max(0.0, sampleRaw(p) - floorDN.x) * scale.x;
    vec4 axial = vec4(sampleRaw(ivec2(hi.x,p.y)), sampleRaw(ivec2(lo.x,p.y)),
                       sampleRaw(ivec2(p.x,hi.y)), sampleRaw(ivec2(p.x,lo.y)));
    vec4 farAxial = vec4(sampleRaw(ivec2(hi2.x,p.y)), sampleRaw(ivec2(lo2.x,p.y)),
                          sampleRaw(ivec2(p.x,hi2.y)), sampleRaw(ivec2(p.x,lo2.y)));
    vec4 diag = vec4(sampleRaw(hi), sampleRaw(lo), sampleRaw(ivec2(lo.x,hi.y)),
                     sampleRaw(ivec2(hi.x,lo.y)));
    axial = max(axial - floorDN.yyzz, vec4(0.0));
    farAxial = max(farAxial - floorDN.x, vec4(0.0));
    float x = (axial.x + axial.y) * scale.y;
    float y = (axial.z + axial.w) * scale.z;
    float xx = (farAxial.x + farAxial.y) * scale.x;
    float yy = (farAxial.z + farAxial.w) * scale.x;
    float d = dot(max(diag - floorDN.w, vec4(0.0)), vec4(scale.w));
    float h = (5.0*c + 4.0*x - xx - d + 0.5*yy) / 8.0;
    float v = (5.0*c + 4.0*y - yy - d + 0.5*xx) / 8.0;
    float g = (4.0*c + 2.0*(x+y) - xx - yy) / 8.0;
    float opposite = (6.0*c + 2.0*d - 1.5*(xx+yy)) / 8.0;
    ivec2 phase = (p ^ redSite) & 1;
    vec3 rgb = phase.y == 0 ? (phase.x == 0 ? vec3(c,g,opposite) : vec3(h,c,v))
                            : (phase.x == 0 ? vec3(v,c,h) : vec3(opposite,g,c));
    return develop(rgb, gain);
}
#else
uniform highp samplerExternalOES cameraInput;
uniform mat4 transform;
uniform bool hlgInput;
vec3 linearSource() {
    vec3 c = texture(cameraInput, (transform * vec4(uv, 0.0, 1.0)).xy).rgb;
    if (hlgInput) {
        vec3 wide = mix((exp((c - 0.55991073) / 0.17883277) + 0.28466892) / 12.0,
                        c * c / 3.0, lessThanEqual(c, vec3(0.5)));
        return mat3(1.66049,-0.12455,-0.01815, -0.58764,1.13290,-0.10058,
                    -0.07285,-0.00835,1.11873) * wide;
    }
    return mix(pow(max((c + 0.099) / 1.099, vec3(0.0)), vec3(1.0 / 0.45)),
               c / 4.5, lessThan(c, vec3(0.081)));
}
#endif

vec3 encode(vec3 rgb) {
    if (transfer == 1) {
        vec3 logCode = 420.0 + 261.5 * log(max((rgb + 0.01) / 0.19, vec3(1e-8))) / log(10.0);
        vec3 toe = 95.0 + rgb * (76.2102946929 / 0.01125);
        return mix(logCode, toe, lessThan(rgb, vec3(0.01125))) / 1023.0;
    }
    vec3 c = clamp(rgb, 0.0, 1.0);
    if (transfer == 2) {
        return mix(0.17883277 * log(max(12.0*c - 0.28466892, vec3(1e-8))) + 0.55991073,
                   sqrt(3.0*c), lessThanEqual(c, vec3(1.0/12.0)));
    }
    return mix(1.099 * pow(c, vec3(0.45)) - 0.099, 4.5*c, lessThan(c, vec3(0.018)));
}
void main() {
    vec3 linear;
    if (gradeProbe) {
        // Four offscreen reference patches exercise the same gamut and transfer as a take.
        int x = int(gl_FragCoord.x);
        linear = x == 0 ? vec3(0.0) : x == 1 ? vec3(0.18) : x == 2 ? vec3(0.9) : vec3(0.7, 0.2, 0.04);
    } else {
        linear = linearSource();
    }
    vec3 rgb = encode(gamut * linear);
    if (useLut) {
        vec3 p = clamp((rgb - domainMin) / (domainMax - domainMin), 0.0, 1.0);
        float n = float(textureSize(lut, 0).x);
        rgb = texture(lut, (p * (n - 1.0) + 0.5) / n).rgb;
    }
    pixel = vec4(rgb, 1.0);
}
