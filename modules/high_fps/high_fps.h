#pragma once
#include <chrono>
#include "nnsdk/nvn/flags.h"

namespace nvn::high_fps {
inline int limit() {
    if (NVN_FLAG("fps_120")) return 120;
    if (NVN_FLAG("fps_90")) return 90;
    return 0;
}

// The game may clamp dt to one 60 Hz tick. Do not silently change its simulation clock.
inline void report(int cap, float dt, float frame_ms) {
    using namespace std::chrono;
    static steady_clock::time_point next{};
    static int reports = 0;
    if (reports >= 6 || steady_clock::now() < next) return;
    ++reports;
    next = steady_clock::now() + seconds(5);
    NVN_LOG("above 60: limit %d, game step %.2f frames at 60 Hz (%.1f ms loop)%s\n", cap, dt * 60, frame_ms,
            dt * 60 > 0.98f ? ": game may run fast; try 60 FPS" : "");
}
}  // namespace nvn::high_fps
