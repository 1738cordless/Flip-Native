#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Sharp-bilinear pixel-perfect sampling + zero-CPU GPU BGRA->RGB swizzle
void main() {
    vec2 texel = vTexCoord * uTexSize;
    vec2 texelFloor = floor(texel);
    vec2 frac = texel - texelFloor;
    vec2 fw = fwidth(texel);
    vec2 smoothFrac = clamp((frac - 0.5) / max(fw, vec2(0.0001)) + 0.5, 0.0, 1.0);
    vec2 uv = (texelFloor + smoothFrac) / uTexSize;
    fragColor = vec4(texture(uTexture, uv).bgr, 1.0);
}
