#pragma once
#include <algorithm>
#include <cmath>

namespace nvnshader::mali_numeric {

inline float wrap_angle(float x) {
    if (!std::isfinite(x)) return x;
    const float turns = std::nearbyint(x * 0.159154943091895f);
    return std::fma(turns, 1.7484555e-7f, std::fma(turns, -6.28318548202514648f, x));
}

inline float finite_color(float x) {
    return std::isnan(x) ? 0.0f : std::clamp(x, -65504.0f, 65504.0f);
}

}  // namespace nvnshader::mali_numeric
