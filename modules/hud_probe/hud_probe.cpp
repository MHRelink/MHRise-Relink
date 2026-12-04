#include "hud_probe.h"
#include "nnsdk/ini.h"
#include "nnsdk/nvn/nvn.h"
#include <chrono>

namespace nvn::hud_probe {
void end_frame(uint64_t frame) {
    static Settings options;
    static auto check_at = std::chrono::steady_clock::time_point{};
    const auto now = std::chrono::steady_clock::now();
    bool checked = false;
    if (now >= check_at) {
        options = settings(nnsdk::ini::read());
        check_at = now + std::chrono::seconds(1);
        checked = true;
    }
    state.finish(options);
    static Range logged;
    const Range active = state.active();
    if (checked && !(active == logged)) {
        NVN_LOG("HUD probe: next frame after %llu, last frame %llu draw calls, hiding [%u,%u); tail uses previous frame\n",
                static_cast<unsigned long long>(frame), static_cast<unsigned long long>(state.previous()),
                active.start, active.start + active.count);
        logged = active;
    }
}
}  // namespace nvn::hud_probe
