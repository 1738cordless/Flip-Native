#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// HD scanlines: crisp bright pixels with fine 4K-aware alternating LCD lines
void main() {
    vec3 col = texture(uTexture, vTexCoord).bgr;
    float line = fract(vTexCoord.y * uTexSize.y * 2.0);
    float scan = smoothstep(0.42, 0.58, line);
    float mask = mix(0.78, 1.0, scan);
    // subtle horizontal RGB stripes for a refined modern scanline look
    float sub = fract(vTexCoord.x * uTexSize.x * 3.0);
    vec3 rgb = mix(vec3(0.90, 0.95, 1.0), vec3(1.0), smoothstep(0.0, 0.35, sub));
    fragColor = vec4(clamp(col * mask * rgb * 1.06, 0.0, 1.0), 1.0);
}
