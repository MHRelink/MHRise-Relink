#include "game_rumble/game_rumble.h"
#include <chrono>
#include <mutex>

namespace {
rise_rumble::Levels frame, published;
std::mutex mutex;
int64_t published_at = 0;
int64_t now() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}
}

// The SDK graph serializes these three calls under graph_mutex().
void rise_rumble::begin() { frame = {}; }
void rise_rumble::target(uint32_t handle, float low, float high) { frame.target(handle, low, high); }
void rise_rumble::commit() {
    std::lock_guard lock(mutex);
    published = frame;
    published_at = now();
}
extern "C" bool rise_rumble_read(float* left, float* right) {
    std::lock_guard lock(mutex);
    const bool current = published_at && now() - published_at <= 120'000'000;
    *left = current ? published.left : 0;
    *right = current ? published.right : 0;
    return current;
}
