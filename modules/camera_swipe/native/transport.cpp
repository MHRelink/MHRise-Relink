#include "camera_swipe/native/transport.h"

#include <atomic>
#include <cmath>
#include <cstring>

namespace camera_swipe {
namespace {
constexpr auto kMaskLifetime = std::chrono::milliseconds(250);
std::atomic<uint64_t> g_dx_bits{0}, g_dy_bits{0};
std::atomic<unsigned> g_direct_mask{0};
std::atomic<int64_t> g_direct_ns{0};
std::atomic<float> g_stick_x{0}, g_stick_y{0};
std::atomic<bool> g_stick_held{false};

int64_t ticks(Clock::time_point at) {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(at.time_since_epoch()).count();
}
void accumulate(std::atomic<uint64_t> &slot, double value) {
    uint64_t old = slot.load(std::memory_order_relaxed);
    for (;;) {
        double sum;
        std::memcpy(&sum, &old, sizeof(sum));
        sum += value;
        uint64_t next;
        std::memcpy(&next, &sum, sizeof(next));
        if (slot.compare_exchange_weak(old, next, std::memory_order_relaxed)) return;
    }
}
} // namespace

void set_direct(unsigned mask, Clock::time_point now) {
    g_direct_mask.store(mask & 3u, std::memory_order_relaxed);
    g_direct_ns.store(ticks(now), std::memory_order_release);
}

unsigned direct_axes(Clock::time_point now) {
    const auto observed = g_direct_ns.load(std::memory_order_acquire);
    const auto current = ticks(now);
    if (observed <= 0 || current < observed || current - observed >
            std::chrono::duration_cast<std::chrono::nanoseconds>(kMaskLifetime).count()) return 0;
    return g_direct_mask.load(std::memory_order_relaxed) & 3u;
}

unsigned add(double dx, double dy, Clock::time_point now) {
    const auto mask = direct_axes(now);
    if ((mask & 1u) && std::isfinite(dx) && dx != 0) accumulate(g_dx_bits, dx);
    if ((mask & 2u) && std::isfinite(dy) && dy != 0) accumulate(g_dy_bits, dy);
    return mask;
}

void take(double &dx, double &dy) {
    const auto x = g_dx_bits.exchange(0, std::memory_order_relaxed);
    const auto y = g_dy_bits.exchange(0, std::memory_order_relaxed);
    std::memcpy(&dx, &x, sizeof(dx));
    std::memcpy(&dy, &y, sizeof(dy));
}

void discard_motion() {
    double dx = 0, dy = 0;
    take(dx, dy);
}

void touch_stick(float x, float y, bool held) {
    g_stick_x.store(held ? x : 0, std::memory_order_relaxed);
    g_stick_y.store(held ? y : 0, std::memory_order_relaxed);
    g_stick_held.store(held, std::memory_order_release);
}

void read_touch_stick(float &x, float &y, bool &held) {
    held = g_stick_held.load(std::memory_order_acquire);
    x = g_stick_x.load(std::memory_order_relaxed);
    y = g_stick_y.load(std::memory_order_relaxed);
}

void reset() {
    set_direct(0);
    double dx = 0, dy = 0;
    take(dx, dy);
    touch_stick(0, 0, false);
}
} // namespace camera_swipe
