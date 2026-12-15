#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Arcade CRT: crisp scanlines with a touch of vertical phosphor glow
void main() {
    vec3 c = texture(uTexture, vTexCoord).bgr;
    float line = sin(vTexCoord.y * uTexSize.y * 3.14159265);
    float scan = mix(0.80, 1.06, line * line);
    vec3 glow = texture(uTexture, vTexCoord + vec2(0.0, 1.0 / uTexSize.y)).bgr;
    c = mix(c, max(c, glow * 0.85), 0.18);
    c *= scan;
    c = pow(max(c, vec3(0.0)), vec3(0.98));
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
