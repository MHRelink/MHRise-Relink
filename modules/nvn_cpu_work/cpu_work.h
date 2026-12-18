// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <algorithm>
#include <cstdint>
#include <vector>

namespace nvn::cpu_work {

// Soft budget: never interrupt a driver compile. All submissions of one presented frame share it.
struct PipelineBudget {
    uint64_t frame = UINT64_MAX, used_us = 0;

    bool exhausted(uint64_t current, bool network, bool disable_offline) {
        if (current != frame) {
            frame = current;
            used_us = 0;
        }
        return network ? used_us >= 200000 : !disable_offline && used_us >= 16000;
    }
};

constexpr uint8_t kStableChecks = 30;

inline bool spread_check(bool enabled, uint8_t stable, uint64_t tick, uint64_t salt) {
    return enabled && stable >= kStableChecks && ((tick + salt) & 3) != 0;
}

inline bool note_check(uint8_t& stable, bool changed) {
    if (changed) stable = 0;
    else if (stable < 255) ++stable;
    return changed;
}

// A dispatch always gets a new set 0. Only a compatible, still-bound set 1 may be omitted.
template<class Layout, class Set>
struct ComputeSets {
    Layout layout{};
    Set bindless{};

    bool need_set1(bool enabled, Layout next, Set set) {
        const bool bind = set && (!enabled || layout != next || bindless != set);
        layout = next;
        bindless = set;
        return bind;
    }
};

// A write can overlap both small uniform copies and large storage copies. Invalidate both indexes.
class CopyStamps {
    static constexpr int bits = 16;
    std::vector<uint32_t> blocks = std::vector<uint32_t>(1 << bits);
    std::vector<uint32_t> pages = std::vector<uint32_t>(1 << bits);
    static uint64_t slot(uint64_t page) { return (page * 0x9E3779B97F4A7C15ULL) >> (64 - bits); }

public:
    void invalidate(uint64_t address, uint64_t size) {
        const uint64_t last = address + std::max<uint64_t>(size, 1) - 1;
        for (uint64_t p = address >> 8; p <= (last >> 8); ++p) ++blocks[slot(p)];
        for (uint64_t p = address >> 12; p <= (last >> 12); ++p) ++pages[slot(p)];
    }
    uint64_t stamp(uint64_t address, uint64_t size) const {
        const bool big = size > (16u << 10);
        const auto& counts = big ? pages : blocks;
        const int shift = big ? 12 : 8;
        const uint64_t last = address + std::max<uint64_t>(size, 1) - 1;
        uint64_t sum = 0;
        for (uint64_t p = address >> shift; p <= (last >> shift); ++p) sum += counts[slot(p)];
        return sum;
    }
};

}  // namespace nvn::cpu_work
