#pragma once

#include <algorithm>
#include <cstdio>

namespace nvn::thermal_hud {

enum class Tone { text, dim, warning, critical };

struct Reading {
    char text[40];
    Tone tone;
};

inline Reading format(float headroom) {
    Reading reading{};
    if (!(headroom >= 0.0f)) {
        std::snprintf(reading.text, sizeof reading.text, "HEAT N/A");
        reading.tone = Tone::dim;
    } else {
        const int percent = static_cast<int>(std::clamp(headroom, 0.0f, 1.0f) * 100.0f + 0.5f);
        std::snprintf(reading.text, sizeof reading.text, "HEAT %d%%", percent);
        reading.tone = headroom >= 0.95f ? Tone::critical : headroom >= 0.8f ? Tone::warning : Tone::text;
    }
    return reading;
}

bool enabled();
Reading current();

}  // namespace nvn::thermal_hud
