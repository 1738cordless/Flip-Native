#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Soft OLED-friendly scanlines + zero-CPU GPU BGRA->RGB swizzle
void main() {
    vec3 color = texture(uTexture, vTexCoord).bgr;
    float scan = sin(vTexCoord.y * uTexSize.y * 3.14159265);
    float factor = mix(0.88, 1.04, scan * scan);
    fragColor = vec4(clamp(color * factor, 0.0, 1.0), 1.0);
}
