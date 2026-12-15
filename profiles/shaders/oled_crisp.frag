#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// OLED Crisp: high-contrast deep blacks & crisp sub-pixel clarity tuned for OLED handhelds
void main() {
    vec2 texel = vTexCoord * uTexSize;
    vec2 f = fract(texel);
    vec2 fw = fwidth(texel);
    vec2 uv = (floor(texel) + clamp((f - 0.5) / max(fw, vec2(0.0001)) + 0.5, 0.0, 1.0)) / uTexSize;
    vec3 c = texture(uTexture, uv).bgr;
    c = pow(max(c, vec3(0.0)), vec3(1.12));
    c = (c - 0.5) * 1.08 + 0.5;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
