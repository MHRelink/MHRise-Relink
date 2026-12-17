#pragma once
#include "widescreen_fov/widescreen_fov.h"
#include "loader/game_window.h"
#include "loader/imports.h"

namespace widescreen_fov {
inline Lenses lenses;
// A failed build/VM check must not be bypassed by a resident script reload.
enum class Driver { Fallback, Native, Disabled };
inline std::atomic<Driver> driver{Driver::Fallback};

inline float camera_aspect() {
    static auto shown = reinterpret_cast<float (*)()>(nnsdk_symbol("nnsdk_widescreen_aspect"));
    const float measured = shown ? shown() : 0;
    return valid(measured) ? measured : float(game_window::shape());
}
} // namespace widescreen_fov
