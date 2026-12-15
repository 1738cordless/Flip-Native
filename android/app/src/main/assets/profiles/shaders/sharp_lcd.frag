#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Sharp LCD: sharp-bilinear pixel scaling with a subtle DS LCD line mask
void main() {
    vec2 texel = vTexCoord * uTexSize;
    vec2 texelFloor = floor(texel);
    vec2 frac = texel - texelFloor;
    vec2 fw = max(fwidth(texel), vec2(0.0001));
    vec2 smoothFrac = clamp((frac - 0.5) / fw + 0.5, 0.0, 1.0);
    vec2 uv = (texelFloor + smoothFrac) / uTexSize;
    vec3 c = texture(uTexture, uv).bgr;
    float mask = 0.94 + 0.06 * sin(vTexCoord.y * uTexSize.y * 3.14159265);
    c = pow(max(c, vec3(0.0)), vec3(1.05)) * mask;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
