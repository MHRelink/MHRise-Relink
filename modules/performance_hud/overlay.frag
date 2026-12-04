#version 450
layout(set = 0, binding = 0, std430) readonly buffer Pixels { uint value[]; } pixels;
layout(push_constant) uniform Box { ivec2 origin; int width; int srgb; } box;
layout(location = 0) out vec4 color;
void main() {
    ivec2 point = ivec2(gl_FragCoord.xy) - box.origin;
    color = unpackUnorm4x8(pixels.value[point.y * box.width + point.x]);
    if (box.srgb != 0)
        color.rgb = mix(pow((color.rgb + 0.055) / 1.055, vec3(2.4)), color.rgb / 12.92,
                        lessThanEqual(color.rgb, vec3(0.04045)));
}
