#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
precision highp int;
in vec2 uv;
out vec4 pixel;
uniform highp samplerExternalOES cameraInput;
uniform highp sampler2D previousFrame;
uniform mat4 transform;
uniform float addScale;
uniform bool firstFrame;
void main() {
    // Store in sensor order so row zero is already the first Bitmap row.
    vec2 p = (transform * vec4(uv.x, 1.0 - uv.y, 0.0, 1.0)).xy;
    vec3 rgb = texture(cameraInput, p).rgb;
    vec3 prior = firstFrame ? vec3(0.0) : texelFetch(previousFrame, ivec2(gl_FragCoord.xy), 0).rgb;
    vec3 sum = addScale > 0.0 ? clamp(prior + rgb * addScale, 0.0, 1.0) : max(prior, rgb);
    pixel = vec4(sum, 1.0);
}
