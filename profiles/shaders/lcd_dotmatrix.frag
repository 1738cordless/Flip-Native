#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Dot Matrix LCD: crisp pixels with rounded LCD dot apertures
void main() {
    vec2 pos = vTexCoord * uTexSize;
    vec2 cell = floor(pos);
    vec2 f = fract(pos);
    vec2 uv = (cell + 0.5) / uTexSize;
    vec3 c = texture(uTexture, uv).bgr;

    vec2 d = abs(f - 0.5);
    float aperture = 1.0 - smoothstep(0.32, 0.50, max(d.x, d.y));
    float glow = 1.0 - smoothstep(0.10, 0.50, length(d));
    c *= mix(0.72, 1.0, mix(aperture, glow, 0.35));
    c = pow(max(c, vec3(0.0)), vec3(1.04));
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
