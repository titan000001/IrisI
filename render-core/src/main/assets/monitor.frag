#version 300 es
precision highp float;
precision highp int;
in vec2 uv;
out vec4 pixel;
uniform highp sampler2D imageTex;
uniform bool topDown, peak;
uniform float threshold, phase;
const vec3 luma = vec3(0.2126, 0.7152, 0.0722);
float y(vec2 p) { return dot(texture(imageTex, p).rgb, luma); }

void main() {
    vec2 p = topDown ? vec2(uv.x, 1.0 - uv.y) : uv;
    vec3 rgb = texture(imageTex, p).rgb;
    if (peak) {
        vec2 dx = dFdx(p), dy = dFdy(p);
        float tl = y(p-dx+dy), tc = y(p+dy), tr = y(p+dx+dy);
        float ml = y(p-dx), mr = y(p+dx);
        float bl = y(p-dx-dy), bc = y(p-dy), br = y(p+dx-dy);
        float gx = tr + 2.0*mr + br - tl - 2.0*ml - bl;
        float gy = tl + 2.0*tc + tr - bl - 2.0*bc - br;
        if (gx*gx + gy*gy >= 0.25) {
            pixel = vec4(0.0, 1.0, 0.68, 1.0);
            return;
        }
    }
    if (dot(rgb, luma) >= threshold) {
        float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / 20.0 - phase));
        rgb = mix(rgb, vec3(stripe), 0.82);
    }
    pixel = vec4(rgb, 1.0);
}
