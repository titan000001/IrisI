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
uniform float white;
uniform mat3 cameraToLinear;

float site(ivec2 p, vec4 scale) {
    // Reflect across the outermost sample to keep Bayer parity at the edge.
    ivec2 end = textureSize(rawInput, 0) - 1;
    p = end - abs(end - abs(p));
    int i = (p.x & 1) + 2 * (p.y & 1);
    return max(0.0, float(texelFetch(rawInput, p, 0).r) - black[i]) * scale[i];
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
    // Malvar-He-Cutler interpolation filters, normalized by 8.
    float c = site(p, scale);
    float x = site(p + ivec2(1,0), scale) + site(p - ivec2(1,0), scale);
    float y = site(p + ivec2(0,1), scale) + site(p - ivec2(0,1), scale);
    float xx = site(p + ivec2(2,0), scale) + site(p - ivec2(2,0), scale);
    float yy = site(p + ivec2(0,2), scale) + site(p - ivec2(0,2), scale);
    float d = site(p + ivec2(1,1), scale) + site(p - ivec2(1,1), scale)
            + site(p + ivec2(-1,1), scale) + site(p - ivec2(-1,1), scale);
    float h = (5.0*c + 4.0*x - xx - d + 0.5*yy) / 8.0;
    float v = (5.0*c + 4.0*y - yy - d + 0.5*xx) / 8.0;
    float g = (4.0*c + 2.0*(x+y) - xx - yy) / 8.0;
    float opposite = (6.0*c + 2.0*d - 1.5*(xx+yy)) / 8.0;
    ivec2 phase = (p ^ redSite) & 1;
    vec3 rgb = phase.y == 0 ? (phase.x == 0 ? vec3(c,g,opposite) : vec3(h,c,v))
                            : (phase.x == 0 ? vec3(v,c,h) : vec3(opposite,g,c));
    return cameraToLinear * rgb;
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
