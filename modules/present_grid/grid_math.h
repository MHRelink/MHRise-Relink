#pragma once

#include <cstdint>

namespace nvn::present_grid::detail {

// Nearest refresh in the grid; half-way points round away from the grid origin.
inline int64_t nearest_refresh(int64_t time_ns, int64_t phase_ns, int64_t period_ns) {
    const int64_t delta = time_ns - phase_ns;
    return phase_ns + (delta >= 0 ? (delta + period_ns / 2) / period_ns
                                  : -((-delta + period_ns / 2) / period_ns)) * period_ns;
}

}  // namespace nvn::present_grid::detail
