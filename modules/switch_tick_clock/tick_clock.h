#pragma once

#include <cstdint>

namespace nvn::switch_tick_clock {

struct Source {
    bool monotonic = false;
    int64_t frequency = 19'200'000;
};

constexpr int64_t kSwitchFrequency = 19'200'000;

constexpr bool near_switch_frequency(uint64_t frequency) {
    if (!frequency || frequency > static_cast<uint64_t>(INT64_MAX)) return false;
    const uint64_t difference = frequency > static_cast<uint64_t>(kSwitchFrequency)
        ? frequency - static_cast<uint64_t>(kSwitchFrequency)
        : static_cast<uint64_t>(kSwitchFrequency) - frequency;
    return difference <= static_cast<uint64_t>(kSwitchFrequency) / 100;
}

constexpr Source select_source(uint64_t reported_frequency, uint64_t measured_frequency,
                               bool force_counter, bool force_clock) {
    const bool counter_valid = reported_frequency <= static_cast<uint64_t>(INT64_MAX) &&
                               near_switch_frequency(reported_frequency) &&
                               near_switch_frequency(measured_frequency);
    const bool use_clock = force_clock || !reported_frequency ||
                           reported_frequency > static_cast<uint64_t>(INT64_MAX) ||
                           (!force_counter && !counter_valid);
    return {use_clock, use_clock ? kSwitchFrequency : static_cast<int64_t>(reported_frequency)};
}

uint64_t read_counter();
const Source& source();
int64_t monotonic_tick();

}  // namespace nvn::switch_tick_clock
