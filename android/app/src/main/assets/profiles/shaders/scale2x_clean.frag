#version 300 es
precision mediump float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexSize;

// Fast EPX / Scale2x-inspired edge-smoothing upscaler for 2D pixel art & crisp UI text
vec3 sampleTex(vec2 uv) {
    return texture(uTexture, clamp(uv, vec2(0.0), vec2(1.0))).bgr;
}

void main() {
    vec2 px = 1.0 / uTexSize;
    vec2 pos = vTexCoord * uTexSize;
    vec2 cell = (floor(pos) + 0.5) * px;
    vec2 sub = fract(pos);

    vec3 C = sampleTex(cell);
    vec3 U = sampleTex(cell + vec2(0.0, -px.y));
    vec3 D = sampleTex(cell + vec2(0.0,  px.y));
    vec3 L = sampleTex(cell + vec2(-px.x, 0.0));
    vec3 R = sampleTex(cell + vec2( px.x, 0.0));

    float thresh = 0.08;
    bool eqUL = distance(U, L) < thresh;
    bool eqUR = distance(U, R) < thresh;
    bool eqDL = distance(D, L) < thresh;
    bool eqDR = distance(D, R) < thresh;
    bool neqUD = distance(U, D) >= thresh;
    bool neqLR = distance(L, R) >= thresh;

    vec3 outCol = C;
    if (neqUD && neqLR) {
        if (sub.x < 0.5 && sub.y < 0.5 && eqUL) outCol = mix(C, U, 0.85);
        else if (sub.x >= 0.5 && sub.y < 0.5 && eqUR) outCol = mix(C, U, 0.85);
        else if (sub.x < 0.5 && sub.y >= 0.5 && eqDL) outCol = mix(C, D, 0.85);
        else if (sub.x >= 0.5 && sub.y >= 0.5 && eqDR) outCol = mix(C, D, 0.85);
    }
    fragColor = vec4(outCol, 1.0);
}
