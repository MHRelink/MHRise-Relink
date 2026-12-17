#pragma once
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>

namespace widescreen_fov {
inline constexpr float kBaseAspect = 16.0f / 9.0f;
inline std::atomic<float> destination{0};
inline float picture() { return destination.load(std::memory_order_relaxed); }
inline bool valid(float aspect) { return aspect > 0.5f && aspect < 6.0f; }
inline void presented(uint32_t width, uint32_t height) {
    if (!height) return;
    const float aspect = float(width) / height;
    if (valid(aspect)) destination.store(aspect, std::memory_order_relaxed);
}

// Rise uses horizontal FOV. The reference is always 16:9, even when the frame itself is already wide.
inline float compensate_horizontal_fov(float base, float aspect) {
    if (!(base > 0 && base < 179) || !valid(aspect) || std::abs(aspect / kBaseAspect - 1) < 0.005f) return base;
    constexpr float rad = 3.14159265358979323846f / 180;
    const bool degrees = base > 3.2f;
    const float angle = degrees ? base * rad : base;
    if (angle >= 3.14159265f) return base;
    const float value = 2 * std::atan(std::tan(angle * 0.5f) * (aspect / kBaseAspect));
    return degrees ? std::min(value / rad, 170.0f) : std::min(value, 2.96f);
}

struct Lens {
    uintptr_t id = 0;
    float base = 0, written = 0;
    float target(float current, float aspect) {
        if (!written || std::abs(current - written) > 0.0001f) base = current;
        return compensate_horizontal_fov(base, aspect);
    }
};

// The four camera events and the Lua fallback share the last successful write.
// Keep only numeric identities, never references into the game's managed heap.
struct Lenses {
    Lens entries[8]{};
    unsigned next = 0;

    template<class Read, class Write>
    void update(uintptr_t id, float aspect, Read read, Write write) {
        if (!id || !valid(aspect)) return;
        Lens* lens = nullptr;
        for (auto& entry : entries) if (entry.id == id) { lens = &entry; break; }
        const bool restore = std::abs(aspect / kBaseAspect - 1) < 0.005f;
        if (restore && !lens) return;
        const float current = read();
        if (!(current > 0 && current < 179)) return;
        Lens pending = lens ? *lens : Lens{id};
        const float wanted = pending.target(current, aspect);
        if (!write(false, restore ? kBaseAspect : aspect)) return;
        if (std::abs(current - wanted) > 0.0001f && !write(true, wanted)) return;
        if (!lens) lens = &entries[next++ % 8];
        pending.written = wanted;
        *lens = restore ? Lens{} : pending;
    }
};
} // namespace widescreen_fov
