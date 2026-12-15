#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Raw passthrough (Shaders OFF) — zero post-processing, pure native DS pixels + GPU .bgr swizzle
void main() {
    fragColor = vec4(texture(uTexture, vTexCoord).bgr, 1.0);
}
