#version 450
// RCAS is adapted from AMD FidelityFX FSR 1 (MIT; attribution and license are in THIRD_PARTY_NOTICES).
layout(binding = 0) uniform sampler2D source;
layout(push_constant) uniform Constants {
    ivec2 offset;
    ivec2 size;
    float sharpness;
} pc;
layout(location = 0) out vec4 color;

const float kLimit = 0.25 - 1.0 / 16.0;

vec3 at(ivec2 p) {
    return texelFetch(source, clamp(p, ivec2(0), pc.size - 1), 0).rgb;
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy) - pc.offset;
    vec3 b = at(p + ivec2(0, -1));
    vec3 d = at(p + ivec2(-1, 0));
    vec3 e = at(p);
    vec3 f = at(p + ivec2(1, 0));
    vec3 h = at(p + ivec2(0, 1));
    vec3 mn4 = min(min(b, d), min(f, h));
    vec3 mx4 = max(max(b, d), max(f, h));
    vec3 hit_min = min(mn4, e) / max(4.0 * mx4, vec3(1e-5));
    vec3 hit_max = (1.0 - max(mx4, e)) / min(4.0 * mn4 - 4.0, vec3(-1e-5));
    vec3 lobe3 = max(-hit_min, hit_max);
    float lobe = max(-kLimit, min(max(lobe3.r, max(lobe3.g, lobe3.b)), 0.0)) * pc.sharpness;
    vec3 c = (lobe * (b + d + f + h) + e) / (4.0 * lobe + 1.0);
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
