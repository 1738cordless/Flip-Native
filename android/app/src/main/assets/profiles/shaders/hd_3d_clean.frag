#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Lightweight HD 3D Clean filter: subtle contrast & DS color-space vibrancy
void main() {
    vec3 c = texture(uTexture, vTexCoord).rgb;
    // Gentle handheld gamma & vibrancy lift (DS panels had washed-out gamma)
    c = pow(max(c, vec3(0.0)), vec3(1.06));
    float luma = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(vec3(luma), c, 1.08);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
