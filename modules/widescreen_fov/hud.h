#pragma once
#include "widescreen_fov/widescreen_fov.h"
#include "nnsdk/game_profile.h"
#include "nnsdk/nvn/queue_state.h"
#include <cstring>

namespace widescreen_fov {
inline constexpr uint64_t kUiVertex = 0xd64b6df7a07194d4ull;

inline float hud_anchor(float x, float width) {
    return x < width / 3 ? 0 : x > width * 2 / 3 ? width : width / 2;
}

// The entire canvas stretches once at presentation. TouchPad needs only the output rectangle.
inline void stretch_radial(float geometry[6]) {
    const float aspect = picture();
    if (valid(aspect)) geometry[5] = aspect;
}

// Only the original-proportions mode needs to cancel a mismatch with the final blit.
inline float hud_scale(const nvn::cmd::SetRenderTargets& rt, const uint8_t* build_id, bool stretch) {
    if (stretch || !game_profile::has_verified_address_features(build_id) || rt.depth || rt.count != 1 || !rt.colors[0]) return 1;
    const auto& desc = rt.colors[0]->desc;
    if (desc.width < 1280 || desc.width > 1920 || desc.height < 720 || desc.height > 1080) return 1;
    const float ui = float(desc.width) / desc.height;
    const float desired = picture();
    if (!valid(desired)) return 1;
    const float scale = ui / desired;
    return std::abs(scale - 1) < 0.01f ? 1 : scale;
}

// Work only on the executor's private vertex UBO0 upload. The UI projection at float 16 is 2/canvasWidth;
// the model translation at 32+12 is in canvas pixels, NOT clip space. The next float after the matrix is kind.
inline bool adjust_hud(uint8_t* bytes, size_t size, const nvn::QueueState& state, uint32_t first, uint64_t count,
                       uint64_t frame, float scale) {
    if (!bytes || size < 49 * sizeof(float) || scale == 1 || !valid(scale)) return false;
    float u[49];
    std::memcpy(u, bytes, sizeof u);
    if (!(u[16] > 0)) return false;
    const float width = 2 / u[16];
    float* m = u + 32;
    if (!(width >= 960 && width <= 6480) || !std::isfinite(m[0]) || !std::isfinite(m[4]) ||
        !std::isfinite(m[1]) || !std::isfinite(m[5]) || !std::isfinite(m[12]) || !std::isfinite(m[13])) return false;
    // Bound only the already resolved CPU vertex span. No secondary index walk or access to GPU-only streams.
    if (state.attribs.empty() || state.streams.empty() || state.attribs[0].format != 0x22 ||
        state.attribs[0].stream || state.streams[0].divisor || !count || count > 4096) return false;
    const auto& vb = state.vertex_buffers[0];
    const uint64_t stride = state.streams[0].stride, offset = state.attribs[0].offset;
    if (!vb.address || stride < offset + 8 || vb.size < offset + 8 ||
        first + count - 1 > (vb.size - offset - 8) / stride) return false;
    float left = m[12], right = left, top = m[13], bottom = top;
    for (uint64_t i = first; i < first + count; ++i) {
        float p[2];
        std::memcpy(p, reinterpret_cast<const void*>(vb.address + i * stride + offset), sizeof p);
        const float x = m[0] * p[0] + m[4] * p[1] + m[12];
        const float y = m[1] * p[0] + m[5] * p[1] + m[13];
        if (!(std::abs(x) < 1e6f && std::abs(y) < 1e6f)) return false;
        left = std::min(left, x); right = std::max(right, x);
        top = std::min(top, y); bottom = std::max(bottom, y);
    }
    // Contiguous parts of a bar or label use one anchor. Floating text keeps its world position.
    struct Run { uint64_t frame; float width, scale, left, right, top, bottom, anchor; };
    static thread_local Run run{};
    const bool wide = right - left >= 1600;
    if (wide && left <= 40 && right >= width - 40) return false;
    if (frame != run.frame || width != run.width || scale != run.scale || left > run.right + 24 ||
        right < run.left - 24 || top > run.bottom + 24 || bottom < run.top - 24) {
        const float x = m[12];
        const float anchor = m[16] == 30 ? x : hud_anchor(x, width);
        run = {frame, width, scale, left, right, top, bottom, anchor};
    } else {
        run.left = std::min(run.left, left); run.right = std::max(run.right, right);
        run.top = std::min(run.top, top); run.bottom = std::max(run.bottom, bottom);
    }
    if (!wide) { m[0] *= scale; m[4] *= scale; }
    m[12] = run.anchor + (m[12] - run.anchor) * scale;
    std::memcpy(bytes + 32 * sizeof(float), m, 16 * sizeof(float));
    return true;
}
} // namespace widescreen_fov
