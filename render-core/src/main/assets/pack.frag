#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D graded;
uniform vec3 luma;
out vec4 pixel;

// RG holds one little-endian high-aligned 10-bit word and BA holds the next.
vec4 words(vec2 codes) {
    uvec2 value = uvec2(round(codes));
    uvec2 lo = (value & 3u) << 6u;
    uvec2 hi = value >> 2u;
    return vec4(lo.x, hi.x, lo.y, hi.y) / 255.0;
}

void main() {
    ivec2 size = textureSize(graded, 0);
    ivec2 dst = ivec2(gl_FragCoord.xy);
    int x = dst.x * 2;
    // The first readback row is the top scanline in encoder coordinates.
    if (dst.y < size.y) {
        int y = size.y - 1 - dst.y;
        vec3 left = texelFetch(graded, ivec2(x,y), 0).rgb;
        vec3 right = texelFetch(graded, ivec2(x+1,y), 0).rgb;
        pixel = words(64.0 + 876.0 * vec2(dot(left,luma), dot(right,luma)));
    } else {
        int y = size.y - 2 * (dst.y - size.y);
        // Sample the midpoint of this 2x2 footprint for centered 4:2:0 chroma.
        vec3 rgb = textureLod(graded, vec2(x+1,y-1) / vec2(size), 0.0).rgb;
        vec2 chroma = (rgb.br - dot(rgb,luma)) / (1.0 - luma.br);
        pixel = words(512.0 + 448.0 * chroma);
    }
}
