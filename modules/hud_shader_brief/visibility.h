#pragma once
#include <cstdint>

namespace nvn::hud {
struct ShaderVisibility {
    int64_t until = 0;
    bool visible(int pending, int64_t now) {
        if (pending > 0) until = now + 2'000'000'000;
        return now < until;
    }
};
}  // namespace nvn::hud
