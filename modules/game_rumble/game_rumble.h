#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace rise_rumble {
struct Levels {
    float left = 0, right = 0;
    void target(uint32_t handle, float low, float high) {
        const int type = handle & 0xff, side = (handle >> 16) & 0xff;
        if (type < 3 || type > 8 || side > 1) return;
        const float level = std::clamp(std::max(std::isfinite(low) ? low : 0.f,
                                              std::isfinite(high) ? high : 0.f), 0.f, 1.f);
        float& value = side == 0 ? left : right;
        value = std::max(value, level);
    }
};
void begin();
void target(uint32_t handle, float low, float high);
void commit();
}
extern "C" bool rise_rumble_read(float* left, float* right);
