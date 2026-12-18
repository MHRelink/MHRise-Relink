#pragma once

#include <algorithm>
#include <bit>
#include <chrono>
#include <cstdint>

namespace nvn::dynres {
// Presentation thread only. The game's 0.1 loading value never counts as an overwrite.
struct Guard {
    using Clock = std::chrono::steady_clock;
    Clock::time_point first_conflict{}, resume{};
    float expected = 0;
    int conflicts = 0, settle = 0, stalled = 0;
    uint32_t gpu_pressure = 0;
    int external_60 = 0;
    uint64_t previous = 0;

    void loading() {
        expected = 0;
        conflicts = stalled = external_60 = 0;
        gpu_pressure = 0;
        settle = 90;
    }
    int64_t budget_ns(int cap, float game_fps, int64_t period) {
        // A single 60 Hz loading request must not lower gameplay resolution.
        external_60 = !cap && game_fps == 60.0f ? std::min(external_60 + 1, 30) : 0;
        return cap > 30 || external_60 == 30 ? period : std::max<int64_t>(period, 33'333'333);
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
        // Compare each GPU sample with its own executor estimate, not a single fast CPU frame for the whole window.
        // 21–23 ms on the GPU can miss a 60 Hz deadline indefinitely without reaching 1.5x the budget.
        const bool at60 = budget >= 16'000'000 && budget <= 17'000'000;
        const double threshold = at60 ? std::max(1.15 * budget, 1.10 * cpu) : std::max(1.5 * budget, 1.25 * cpu);
        const bool heavy = count && last(0) > threshold;
        gpu_pressure = (gpu_pressure << 1) | heavy;
        if (count < 30 || since_change < 60) return false;
        if (cpu >= 0.85 * budget)
            return !settle && heavy && std::popcount(gpu_pressure & ((1u << 30) - 1)) >= 24;
        double sum = 0;
        for (int i = 0; i < 8; ++i) sum += last(i);
        if (sum > 8 * 1.25 * budget) return true;
        if (settle) return false;
        for (int i = 8; i < 30; ++i) sum += last(i);
        return sum > 30 * 0.93 * budget;
    }
};
}  // namespace nvn::dynres
