#include <cassert>
#include <cstdint>
#include <unordered_map>
#include <string>
#include <vector>

#if __has_include("performance_hud/performance_hud.h")
#include "performance_hud/performance_hud.h"
static void overlay_test() {
    using namespace nvn::performance_hud;
    const std::unordered_map<std::string, std::string> empty;
    const auto defaults = settings(empty);
    assert(defaults.position == 0 && defaults.size == 1 && defaults.horizontal == 0 && defaults.opacity == 100);
    auto options = settings(std::unordered_map<std::string, std::string>{{"hud_pos", "5"}, {"hud_size", "2"},
            {"hud_horizontal", "1"}, {"hud_opacity", "0"}});
    assert(options.position == 5 && options.size == 2 && options.horizontal == 1 && options.opacity == 0);
    const auto invalid = settings(std::unordered_map<std::string, std::string>{{"hud_pos", "-1"}, {"hud_size", "3"},
            {"hud_horizontal", "true"}, {"hud_opacity", "999999999999999999999999"}});
    assert(invalid.position == 0 && invalid.size == 1 && invalid.horizontal == 0 && invalid.opacity == 100);
    constexpr uint32_t background = 0xff0e0c0c, text = 0xff6ed250;
    std::vector<uint32_t> raster(360 * 170, background);
    for (int y = 8; y < 22; ++y)
        for (int x = 8; x < 18; ++x) raster[y * 360 + x] = text;
    for (int y = 28; y < 42; ++y)
        for (int x = 8; x < 48; ++x) raster[y * 360 + x] = text;
    auto image = arrange(raster.data(), 360, 64, 50, true, false, defaults, 1920, 1080);
    assert(image.x == 8 && image.y == 8 && image.width == 64 && image.height == 50);
    assert(image.pixels[8 * 64 + 8] == text && image.pixels[0] == background);
    for (int position = 0; position < 6; ++position) {
        options = defaults;
        options.position = position;
        image = arrange(raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
        const int expected_x[] = {8, 928, 1848};
        assert(image.x == expected_x[position % 3]);
        assert(image.y == (position < 3 ? 8 : 1022));
    }
    options = defaults;
    options.opacity = 0;
    image = arrange(raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
    assert((image.pixels[0] >> 24) == 0 && image.pixels[8 * 64 + 8] == text);
    options.opacity = 40;
    image = arrange(raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
    assert((image.pixels[0] >> 24) == 102 && (image.pixels[8 * 64 + 8] >> 24) == 255);
    options = defaults;
    options.horizontal = 1;
    image = arrange(raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
    assert(image.height == 30 && image.width == 82);
    assert(image.pixels[8 * image.width + 8] == text);
    assert(image.pixels[8 * image.width + 34] == text);
    image = arrange(raster.data(), 360, 64, 50, true, false, options, 50, 1080);
    assert(image.width <= 34 && image.height > 15);  // Wrap, rather than run past the screen edge.
    std::vector<uint32_t> bgr(44 * 26, 0xff0c0c0e);
    bgr[3 * 44 + 4] = 0xff50d26e;
    options = defaults;
    options.opacity = 0;
    image = arrange(bgr.data(), 44, 44, 26, false, true, options, 1920, 1080);
    assert(image.pixels[3 * 44 + 4] == text);
    assert(image.pixels[0] == 0x000e0c0c);
    assert(arrange(nullptr, 0, 0, 0, false, false, options, 1920, 1080).pixels.empty());
}
#endif

#if __has_include("hud_probe/hud_probe.h")
#include "hud_probe/hud_probe.h"
static void probe_test() {
    using namespace nvn::hud_probe;
    assert((parse(" 5 , 10 ", 1995) == Range{5, 10}));
    for (const char* invalid : {"", "5", "-1,2", "1,-2", "1,61", "1996,1", "1,2 trailing", "1,2,3",
                               "9999999999999999999999,1"})
        assert(parse(invalid, 1995).count == 0);
    auto options = settings(std::unordered_map<std::string, std::string>{{"hud_probe_tail", "5,10"}});
    State probe;
    for (int i = 0; i < 100; ++i) assert(!probe.skip_draw());
    probe.finish(options);
    assert(probe.previous() == 100 && (probe.active() == Range{85, 10}));
    int hidden = 0;
    for (int i = 0; i < 100; ++i) {
        const bool skipped = probe.skip_draw();
        hidden += skipped;
        assert(skipped == (i >= 85 && i < 95));
        assert(probe.index() == uint64_t(i));
    }
    assert(hidden == 10);
    options.absolute = {2, 3};
    probe.finish(options);
    assert((probe.active() == Range{2, 3}));
    for (int i = 0; i < 10; ++i) assert(probe.skip_draw() == (i >= 2 && i < 5));
    probe.finish({});
    assert(probe.active().count == 0);
    for (int i = 0; i < 4; ++i) assert(!probe.skip_draw());
    probe.finish({{0, 60}, {}});
    assert((probe.active() == Range{0, 4}));
    probe.finish({{1995, 60}, {}});
    assert(probe.active().count == 0);
}
#endif

int main() {
#if __has_include("performance_hud/performance_hud.h")
    overlay_test();
#endif
#if __has_include("hud_probe/hud_probe.h")
    probe_test();
#endif
}
