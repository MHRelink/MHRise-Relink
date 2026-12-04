#pragma once
#include <cmath>
#include <cstdint>

namespace nvn::draw_distance {

inline float scale(bool quarter, bool third, bool half, bool three_quarters) {
    return quarter ? 0.25f : third ? 1.0f / 3.0f : half ? 0.5f : three_quarters ? 0.75f : 1.0f;
}

class Ratio {
    const void* owner_ = nullptr;
    float game_ = 0, last_ = 0;
    bool applied_ = false;
public:
    float update(const void* owner, float current, float fraction) {
        if (!std::isfinite(current) || current <= 0 || !std::isfinite(fraction)
                || fraction < 0.25f || fraction > 1.0f) return current;
        if (owner != owner_ || !applied_ || current != last_) game_ = current;
        owner_ = owner;
        const float target = game_ / fraction;
        if (!std::isfinite(target)) return current;
        last_ = target;
        applied_ = fraction != 1.0f;
        return target;
    }
};

#if defined(NVN_FLAG)
inline void apply(uint8_t* renderer) {
    if (!renderer) return;
    // The enclosing game_tweaks build checks verify this Renderer's ratio setter.
    auto* ratio = reinterpret_cast<volatile float*>(renderer + 0x1a30);
    static Ratio state;
    const float fraction = scale(NVN_FLAG("draw_distance_25"), NVN_FLAG("draw_distance_33"),
                                 NVN_FLAG("draw_distance_50"), NVN_FLAG("draw_distance_75"));
    const float current = *ratio;
    const float target = state.update(renderer, current, fraction);
    if (current != target && std::isfinite(target)) {
        *ratio = target;
        NVN_LOG("game settings: render distance %.0f%% (small-object culling ratio %g -> %g)\n",
                fraction * 100.0f, current, target);
    }
}
#endif

}  // namespace nvn::draw_distance
