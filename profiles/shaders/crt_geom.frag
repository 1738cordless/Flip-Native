#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// CRT Geometric: curved glass, scanlines, RGB aperture triads and soft vignette
void main() {
    vec2 uv = vTexCoord;
    vec2 cc = uv - 0.5;
    float r2 = dot(cc, cc);
    uv = 0.5 + cc * (1.0 + r2 * 0.12);
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    vec3 c = texture(uTexture, uv).bgr;

    float scan = 0.5 + 0.5 * sin(uv.y * uTexSize.y * 6.2831853);
    c *= mix(0.72, 1.08, scan);

    float px = floor(uv.x * uTexSize.x * 2.0);
    vec3 triad = vec3(
        0.92 + 0.12 * step(mod(px, 3.0), 0.5),
        0.92 + 0.12 * step(mod(px + 1.0, 3.0), 0.5),
        0.92 + 0.12 * step(mod(px + 2.0, 3.0), 0.5)
    );
    c *= triad;

    float vig = 1.0 - smoothstep(0.18, 0.72, r2) * 0.45;
    c *= vig;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
