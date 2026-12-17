#pragma once

#include <algorithm>
#include <chrono>
#include <cstdint>

namespace nvn::dynres {
// Presentation thread only. The game's 0.1 loading value never counts as an overwrite.
struct Guard {
    using Clock = std::chrono::steady_clock;
    Clock::time_point first_conflict{}, resume{};
    float expected = 0;
    int conflicts = 0, settle = 0, stalled = 0;
    uint64_t previous = 0;

    void loading() {
        expected = 0;
        conflicts = stalled = 0;
        settle = 90;
    }
    bool yielding(float actual, Clock::time_point now) {
        if (now < resume) return true;
        if (!expected || actual == expected) return false;
        if (!conflicts || now - first_conflict > std::chrono::seconds(2)) {
            first_conflict = now;
            conflicts = 0;
        }
        if (++conflicts < 4) return false;
        resume = now + std::chrono::seconds(10);
        loading();
        return true;
    }
    // log_pace drains these counters. A reset alone is not a compilation stall.
    bool disturbed(uint64_t sum) {
        stalled = sum > previous ? std::min(stalled + 1, 31) : 0;
        previous = sum;
        return stalled > 0 && stalled <= 30;
    }
    template<class Sample>
    bool step_down(int count, int since_change, double budget, int64_t cpu, Sample last) {
        if (settle) --settle;  // once per accepted GPU sample, even at the lowest level
        if (count < 30 || since_change < 60 || cpu >= 0.85 * budget) return false;
        double sum = 0;
        for (int i = 0; i < 8; ++i) sum += last(i);
        if (sum > 8 * 1.25 * budget) return true;
        if (settle) return false;
        for (int i = 8; i < 30; ++i) sum += last(i);
        return sum > 30 * 0.93 * budget;
    }
};

inline int64_t budget_ns(int cap, int64_t period) {
    // Loading screens and temporary 60 Hz requests are not a higher gameplay target.
    return cap > 30 ? period : std::max<int64_t>(period, 33'333'333);
}
}  // namespace nvn::dynres
