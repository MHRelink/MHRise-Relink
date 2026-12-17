#pragma once

#include <chrono>
#include <cstdint>

namespace camera_swipe {
using Clock = std::chrono::steady_clock;

// Adds normalized drag distances only for the axes learned by the active player camera.
// Returns the fresh direct-axis mask so Android can keep every other axis on its stick path.
unsigned add(double dx, double dy, Clock::time_point now = Clock::now());
void set_direct(unsigned mask, Clock::time_point now = Clock::now());
unsigned direct_axes(Clock::time_point now = Clock::now());
void take(double &dx, double &dy);
void discard_motion();
void touch_stick(float x, float y, bool held);
void read_touch_stick(float &x, float &y, bool &held);
void reset();
} // namespace camera_swipe
