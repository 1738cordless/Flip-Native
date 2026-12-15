#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Soft HD scanlines: even, gentle darkening between lines without harsh banding
void main() {
    vec3 col = texture(uTexture, vTexCoord).bgr;
    float wave = 0.5 + 0.5 * cos(vTexCoord.y * uTexSize.y * 6.2831853);
    float gain = mix(0.86, 1.05, wave);
    // mild contrast polish
    col = clamp((col - 0.5) * 1.05 + 0.5, 0.0, 1.0);
    fragColor = vec4(clamp(col * gain, 0.0, 1.0), 1.0);
}
