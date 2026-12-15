#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Authentic DS Lite LCD sub-pixel grid + zero-CPU GPU BGRA->RGB swizzle
void main() {
    vec2 pos = vTexCoord * uTexSize;
    vec2 grid = fract(pos);
    vec3 color = texture(uTexture, (floor(pos) + 0.5) / uTexSize).bgr;

    float maskX = smoothstep(0.0, 0.12, grid.x) * smoothstep(1.0, 0.88, grid.x);
    float maskY = smoothstep(0.0, 0.12, grid.y) * smoothstep(1.0, 0.88, grid.y);
    float lcdMask = mix(0.84, 1.0, maskX * maskY);

    color = pow(max(color, vec3(0.0)), vec3(1.08)) * lcdMask;
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
