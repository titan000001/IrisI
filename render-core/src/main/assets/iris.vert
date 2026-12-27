#version 300 es
uniform vec2 crop;
uniform int turns;
uniform bool mirror;
uniform bool mirrorY;
out vec2 uv;
void main() {
    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
    if (mirror) p.x = 1.0 - p.x;
    if (mirrorY) p.y = 1.0 - p.y;
    if (turns == 1) p = vec2(1.0 - p.y, p.x);
    if (turns == 2) p = 1.0 - p;
    if (turns == 3) p = vec2(p.y, 1.0 - p.x);
    uv = (p - 0.5) * crop + 0.5;
}
