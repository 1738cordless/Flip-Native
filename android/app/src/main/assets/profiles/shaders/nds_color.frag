#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Authentic Nintendo DS LCD color-space correction (matches real DS Lite / DSi display gamut)
// with crisp sharp-bilinear pixel sampling.
void main() {
    vec2 texel = vTexCoord * uTexSize;
    vec2 texelFloor = floor(texel);
    vec2 frac = texel - texelFloor;
    vec2 fw = fwidth(texel);
    vec2 smoothFrac = clamp((frac - 0.5) / max(fw, vec2(0.0001)) + 0.5, 0.0, 1.0);
    vec2 uv = (texelFloor + smoothFrac) / uTexSize;

    vec3 c = texture(uTexture, uv).bgr;
    c = pow(max(c, vec3(0.0)), vec3(2.2));
    // Authentic DS LCD primary color matrix (softens oversaturated raw RGB555 colors)
    mat3 dsMat = mat3(
        0.84, 0.08, 0.04,
        0.10, 0.80, 0.14,
        0.06, 0.12, 0.82
    );
    c = clamp(dsMat * c, 0.0, 1.0);
    c = pow(c, vec3(1.0 / 2.2));
    fragColor = vec4(c, 1.0);
}
