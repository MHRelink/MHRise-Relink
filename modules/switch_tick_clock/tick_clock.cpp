#include "switch_tick_clock/tick_clock.h"

#include <time.h>
#include <unistd.h>

#include <cstdio>

#include "nnsdk/nvn/flags.h"

namespace nvn::switch_tick_clock {
namespace {

int64_t monotonic_ns(clockid_t clock) {
    timespec time{};
    if (clock_gettime(clock, &time) != 0) return 0;
    return static_cast<int64_t>(time.tv_sec) * 1'000'000'000 + time.tv_nsec;
}

uint64_t read_frequency() {
    uint64_t frequency;
    asm volatile("mrs %0, cntfrq_el0" : "=r"(frequency));
    return frequency;
}

}  // namespace

uint64_t read_counter() {
    uint64_t counter;
    asm volatile("isb; mrs %0, cntvct_el0" : "=r"(counter));
    return counter;
}

const Source& source() {
    static const Source selected = [] {
        const uint64_t reported = read_frequency();
        const int64_t start_ns = monotonic_ns(CLOCK_MONOTONIC_RAW);
        const uint64_t start_counter = read_counter();
        usleep(20'000);
        const uint64_t end_counter = read_counter();
        const int64_t end_ns = monotonic_ns(CLOCK_MONOTONIC_RAW);
        const uint64_t measured = end_ns > start_ns && end_counter >= start_counter
            ? static_cast<uint64_t>(static_cast<long double>(end_counter - start_counter) * 1'000'000'000.0L /
                                    static_cast<long double>(end_ns - start_ns) + 0.5L)
            : 0;
        const bool force_counter = NVN_FLAG("tick_counter");
        const bool force_clock = NVN_FLAG("tick_clock");
        const Source result = select_source(reported, measured, force_counter, force_clock);
        NVN_LOG("system tick: cntfrq_el0 %llu Hz, measured %llu Hz; using %s%s\n",
                static_cast<unsigned long long>(reported), static_cast<unsigned long long>(measured),
                result.monotonic ? "CLOCK_MONOTONIC at 19.2 MHz" : "cntvct_el0",
                force_clock ? " (tick_clock)" : force_counter ? " (tick_counter)" : "");
        return result;
    }();
    return selected;
}

int64_t monotonic_tick() {
    const int64_t ns = monotonic_ns(CLOCK_MONOTONIC);
    return ns / 625 * 12 + ns % 625 * 12 / 625;
}

}  // namespace nvn::switch_tick_clock
