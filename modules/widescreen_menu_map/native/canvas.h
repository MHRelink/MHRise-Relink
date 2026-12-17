#pragma once
#include <cmath>

namespace widescreen_menu_map {
struct Canvas {
    double width{}, height{};
    explicit operator bool() const { return width > 0 && height > 0; }
};
// APK register functions 0x1836c4 / 0x1837e8: the UI's authored
// 1920x1080 box expands along one axis, independently of framebuffer pixels.
inline Canvas canvas_for_shape(double shape) {
    if (!std::isfinite(shape) || shape <= 0 || std::fabs(shape / (16.0 / 9.0) - 1) < 0.005)
        return {};
    return shape > 16.0 / 9.0 ? Canvas{1080 * shape, 1080} : Canvas{1920, 1920 / shape};
}
} // namespace widescreen_menu_map
