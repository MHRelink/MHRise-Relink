// See game_window.h. Found by yun-wulian (github.com/yun-wulian/mhrise-recomp): Rise 16.0.1 builds its window with the
// sizes as literal numbers, 1280x720 handheld and 1920x1080 docked, once as it starts and again when the operation
// mode changes, and SceneView takes them from there. Each is a `movz wN, #value`; the new size goes in its place.
//
// The height stays and the width grows to the shape, but no further than 1920: the engine keeps a 1920x1080
// presentation texture in both modes, so a shape wider than 1920/720 takes off lines instead.

#include "loader/game_window.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <utility>

#include "loader/imports.h"
#include "loader/nso.h"
#include "nnsdk/ini.h"

namespace game_window {
namespace {

std::atomic<double> configured_shape{0};

// The shape chosen in the settings (0: the game's own 16:9)
double chosen_shape(int width, int height) {
    if (nnsdk::ini::on("aspect_4_3")) return 4.0 / 3.0;
    if (nnsdk::ini::on("aspect_16_10")) return 16.0 / 10.0;
    if (nnsdk::ini::on("aspect_21_9")) return 21.0 / 9.0;
    if (nnsdk::ini::on("aspect_stretch") && width > 0 && height > 0)
        return double(std::max(width, height)) / std::min(width, height);  // (the game starts in landscape)
    return 0;
}

// A size of `shape` for the game's w x h: its height, unless that would be wider than 1920
std::pair<int, int> fit(double shape, int w, int h) {
    const double lines = std::min({std::max(w / shape, double(h)), 1920 / shape, 1080.0});
    return {std::max(1, int(std::lround(lines * shape))), std::max(1, int(std::lround(lines)))};
}

}  // namespace

void configure(Module& main, int width, int height) {
    configured_shape.store(0, std::memory_order_relaxed);
    const double shape = chosen_shape(width, height);
    if (shape <= 0 || std::fabs(shape / (16.0 / 9.0) - 1.0) < 0.005) return;
    const auto sites = sites_for_build(main.build_id);
    if (main.seg_off[0] != 0 || main.seg_size[0] > main.size ||
        !matches(sites, main.base, main.seg_size[0])) {
        printf("[display] game window profile mismatch: keeping the original window\n");
        return;
    }
#if __has_include("widescreen_fov/hud.h")
    // Keep GUI masks, portraits and controls on one canvas. The camera follows the presented aspect.
    const auto stretch = reinterpret_cast<bool (*)()>(nnsdk_symbol("nnsdk_stretch_hud"));
    if (stretch && stretch()) {
        configured_shape.store(16.0 / 9.0, std::memory_order_release);
        printf("[display] HUD stretch: original 16:9 canvas, camera and output %.3f\n", shape);
        return;
    }
#endif
    const auto handheld = fit(shape, 1280, 720), docked = fit(shape, 1920, 1080);
    for (const Site& s : sites) {
        const auto& size = s.docked ? docked : handheld;
        *reinterpret_cast<uint32_t*>(main.addr(s.offset)) = movz(s.reg, unsigned(s.width ? size.first : size.second));
    }
    configured_shape.store(shape, std::memory_order_release);
    printf("[display] the game's window at %.3f: %dx%d handheld, %dx%d docked\n", shape, handheld.first, handheld.second,
           docked.first, docked.second);
}

double shape() { return configured_shape.load(std::memory_order_acquire); }

}  // namespace game_window
