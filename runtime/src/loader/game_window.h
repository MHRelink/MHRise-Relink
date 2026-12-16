#pragma once
#include "nnsdk/game_profile.h"
#include <cstring>
#include <span>
// The game's window at the aspect ratio chosen in the settings (Display → Aspect ratio), so the game renders the
// wider picture itself, with more of the world to the sides, instead of a 16:9 one widened (game_window.cpp).

struct Module;

namespace game_window {
struct Site {
    uint32_t offset;
    unsigned reg, original;
    bool width, docked;
};
inline constexpr uint32_t movz(unsigned reg, unsigned value) { return 0x52800000u | (value << 5) | reg; }
inline constexpr Site kUsSites[] = {
    {0x6b03988, 3, 720, false, false}, {0x6b0398c, 2, 1280, true, false},
    {0x6b03b50, 3, 1080, false, true}, {0x6b03b54, 2, 1920, true, true},
    {0x6bbdefc, 22, 1280, true, false}, {0x6bbdf00, 24, 720, false, false},
    {0x6bbde3c, 22, 1920, true, true}, {0x6bbdc8c, 25, 1080, false, true},
};
// Verified in JP 16.0.2's startup and operation-mode window calls, using ELF virtual addresses.
inline constexpr Site kJpSites[] = {
    {0x6b0f838, 3, 720, false, false}, {0x6b0f83c, 2, 1280, true, false},
    {0x6b0fa00, 3, 1080, false, true}, {0x6b0fa04, 2, 1920, true, true},
    {0x6bcad54, 22, 1280, true, false}, {0x6bcad58, 24, 720, false, false},
    {0x6bcac94, 22, 1920, true, true}, {0x6bcaae4, 25, 1080, false, true},
};
inline std::span<const Site> sites_for_build(const uint8_t* build_id) {
    const auto* p = game_profile::for_build_id(build_id);
    if (p == &game_profile::kUs1601) return kUsSites;
    if (p == &game_profile::kJp1602) return kJpSites;
    return {};
}
inline bool matches(std::span<const Site> sites, const uint8_t* base, size_t text_size) {
    if (!base || sites.empty()) return false;
    for (const Site& s : sites) {
        uint32_t code;
        if (uint64_t(s.offset) + sizeof code > text_size) return false;
        std::memcpy(&code, base + s.offset, sizeof code);
        if (code != movz(s.reg, s.original)) return false;
    }
    return true;
}

// Before the game starts: width and height are the phone's window (for Stretch). The patch takes effect from the
// game's start; changed while it runs, the next start.
void configure(Module& main, int width, int height);

// Non-zero only after configure validated and patched every window site. This is
// a game-window ratio, not the phone's aspect or the renderer's framebuffer size.
double shape();

}  // namespace game_window
