#include <cassert>
#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <new>
#include <unordered_map>
#include <string>
#include <vector>

static bool count_allocations = false;
static size_t allocation_count = 0;

void* operator new(size_t size) {
    if (count_allocations) ++allocation_count;
    if (void* memory = std::malloc(size ? size : 1)) return memory;
    throw std::bad_alloc();
}
void* operator new[](size_t size) { return ::operator new(size); }
void operator delete(void* memory) noexcept { std::free(memory); }
void operator delete[](void* memory) noexcept { std::free(memory); }
void operator delete(void* memory, size_t) noexcept { std::free(memory); }
void operator delete[](void* memory, size_t) noexcept { std::free(memory); }

#if __has_include("performance_hud/performance_hud.h")
#include "performance_hud/performance_hud.h"
// Pre-reuse implementation: compare every output pixel and count its temporary allocations.
namespace overlay_reference {
using namespace nvn::performance_hud;
inline Image arrange(const uint32_t* source, int stride, int width, int height, bool stats,
                     bool bgra, Settings options, int screen_width, int screen_height) {
    Image out;
    if (!source || width <= 0 || height <= 0 || stride < width || screen_width <= 16 || screen_height <= 16)
        return out;
    options.position = std::clamp(options.position, 0, 5);
    options.size = std::clamp(options.size, 0, 2);
    options.opacity = std::clamp(options.opacity, 0, 100);
    const int base = stats ? 2 : 3;
    int scale = options.size + (stats ? 1 : 2);
    while (scale > 1 && (width * scale / base > screen_width - 16 ||
            (!options.horizontal && height * scale / base > screen_height - 16))) --scale;
    // The old raster stores its background in the swapchain's channel order.
    const uint32_t backdrop = bgra ? 0xff0c0c0eu : 0xff0e0c0cu;
    const auto is_background = [&](uint32_t pixel) { return (pixel & 0xffffffu) == (backdrop & 0xffffffu); };
    const auto pixel_color = [&](uint32_t pixel) {
        if (is_background(pixel)) pixel = (pixel & 0xffffffu) | (uint32_t(options.opacity * 255 / 100) << 24);
        if (bgra) pixel = (pixel & 0xff00ff00u) | ((pixel & 0xffu) << 16) | ((pixel >> 16) & 0xffu);
        return pixel;
    };
    struct Part { int sx, sy, sw, sh, dx, dy; };
    std::vector<Part> parts;
    if (stats && options.horizontal) {
        const int pad = 4 * scale, line = 10 * scale;
        int x = pad, y = pad, right = 0;
        const int count = (height - 10) / 20;
        if (count <= 0) return out;
        for (int row = 0; row < count; ++row) {
            const int sy = 8 + row * 20;
            int last = 8;
            for (int yy = sy; yy < std::min(sy + 14, height); ++yy)
                for (int xx = 8; xx < width; ++xx)
                    if (!is_background(source[yy * stride + xx])) last = std::max(last, xx + 1);
            const int sw = std::max(2, last - 8), span = (sw * scale + 1) / 2;
            if (x > pad && x + span + pad > screen_width - 16) x = pad, y += line;
            parts.push_back({8, sy, sw, std::min(14, height - sy), x, y});
            right = std::max(right, x + span + pad);
            x += span + 8 * scale;
        }
        out.width = std::min(right, screen_width - 16);
        out.height = std::min(y + 7 * scale + pad, screen_height - 16);
    } else {
        out.width = std::min(width * scale / base, screen_width - 16);
        out.height = std::min(height * scale / base, screen_height - 16);
        parts.push_back({0, 0, width, height, 0, 0});
    }
    if (out.width <= 0 || out.height <= 0) return {};
    out.pixels.assign(size_t(out.width) * out.height, pixel_color(backdrop));
    for (const Part& part : parts) {
        const int pw = (part.sw * scale + base - 1) / base;
        const int ph = (part.sh * scale + base - 1) / base;
        for (int y = 0; y < ph && y + part.dy < out.height; ++y)
            for (int x = 0; x < pw && x + part.dx < out.width; ++x)
                out.pixels[size_t(y + part.dy) * out.width + x + part.dx] = pixel_color(
                    source[(part.sy + std::min(part.sh - 1, y * base / scale)) * stride +
                           part.sx + std::min(part.sw - 1, x * base / scale)]);
    }
    const int column = options.position % 3;
    out.x = column == 0 ? 8 : column == 1 ? (screen_width - out.width) / 2 : screen_width - 8 - out.width;
    out.y = options.position < 3 ? 8 : screen_height - 8 - out.height;
    return out;
}

}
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
    Image image;
    arrange(image, raster.data(), 360, 64, 50, true, false, defaults, 1920, 1080);
    assert(image.x == 8 && image.y == 8 && image.width == 64 && image.height == 50);
    assert(image.pixels[8 * 64 + 8] == text && image.pixels[0] == background);
    for (int position = 0; position < 6; ++position) {
        options = defaults;
        options.position = position;
        arrange(image, raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
        const int expected_x[] = {8, 928, 1848};
        assert(image.x == expected_x[position % 3]);
        assert(image.y == (position < 3 ? 8 : 1022));
    }
    options = defaults;
    options.opacity = 0;
    arrange(image, raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
    assert((image.pixels[0] >> 24) == 0 && image.pixels[8 * 64 + 8] == text);
    options.opacity = 40;
    arrange(image, raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
    assert((image.pixels[0] >> 24) == 102 && (image.pixels[8 * 64 + 8] >> 24) == 255);
    options = defaults;
    options.horizontal = 1;
    arrange(image, raster.data(), 360, 64, 50, true, false, options, 1920, 1080);
    assert(image.height == 30 && image.width == 82);
    assert(image.pixels[8 * image.width + 8] == text);
    assert(image.pixels[8 * image.width + 34] == text);
    arrange(image, raster.data(), 360, 64, 50, true, false, options, 50, 1080);
    assert(image.width <= 34 && image.height > 15);  // Wrap, rather than run past the screen edge.
    std::vector<uint32_t> bgr(44 * 26, 0xff0c0c0e);
    bgr[3 * 44 + 4] = 0xff50d26e;
    options = defaults;
    options.opacity = 0;
    arrange(image, bgr.data(), 44, 44, 26, false, true, options, 1920, 1080);
    assert(image.pixels[3 * 44 + 4] == text);
    assert(image.pixels[0] == 0x000e0c0c);
    arrange(image, nullptr, 0, 0, 0, false, false, options, 1920, 1080);
    assert(image.pixels.empty() && image.x == 0 && image.y == 0 && image.width == 0 && image.height == 0);
}

static void overlay_reuse_test() {
    using namespace nvn::performance_hud;
    constexpr int stride = 400;
    std::vector<uint32_t> raster(stride * 250);
    Image image;
    size_t cases = 0;
    const auto check = [&](const uint32_t* source, int source_stride, int width, int height, bool stats,
                           bool bgra, Settings options, int screen_width, int screen_height) {
        const Image old = overlay_reference::arrange(source, source_stride, width, height, stats,
                bgra, options, screen_width, screen_height);
        arrange(image, source, source_stride, width, height, stats, bgra, options, screen_width, screen_height);
        assert(image.x == old.x && image.y == old.y && image.width == old.width && image.height == old.height);
        assert(image.pixels == old.pixels);
        ++cases;
    };
    struct Extent { int width, height; };
    for (bool bgra : {false, true}) {
        const uint32_t backdrop = bgra ? 0xff0c0c0eu : 0xff0e0c0cu;
        for (size_t i = 0; i < raster.size(); ++i)
            raster[i] = i % 13 < 9 ? backdrop : 0x80000000u | (uint32_t(i) * 0x41c64e6du & 0xffffffu);
        for (const auto source : {Extent{44, 26}, {64, 50}, {360, 170}, {360, 190}, {360, 250}, {1, 1}})
            for (const auto screen : {Extent{1920, 1080}, {100, 70}, {17, 17}})
                for (bool stats : {false, true})
                    for (int horizontal : {0, 1})
                        for (int size : {0, 1, 2})
                            for (int position : {0, 2, 5})
                                for (int opacity : {0, 40, 100})
                                    check(raster.data(), stride, source.width, source.height, stats, bgra,
                                            {position, size, horizontal, opacity}, screen.width, screen.height);
    }
    for (const auto source : {Extent{0, 50}, {-1, 50}, {64, 0}, {64, -1}})
        check(raster.data(), stride, source.width, source.height, true, false, {}, 1920, 1080);
    check(nullptr, stride, 64, 50, true, false, {}, 1920, 1080);
    check(raster.data(), 63, 64, 50, true, false, {}, 1920, 1080);
    check(raster.data(), stride, 64, 50, true, false, {}, 16, 1080);
    check(raster.data(), stride, 64, 50, true, false, {}, 1920, 16);
    check(raster.data(), stride, 64, 50, true, false, {-1, -1, 1, -1}, 1920, 1080);
    check(raster.data(), stride, 64, 50, true, false, {99, 99, 1, 101}, 1920, 1080);

    for (int height : {150, 190, 250}) for (int horizontal : {0, 1}) {
        const Settings options{5, 2, horizontal, 40};
        Image repeated;
        arrange(repeated, raster.data(), stride, 360, height, true, false, options, 1920, 1080);
        allocation_count = 0;
        count_allocations = true;
        for (int i = 0; i < 100; ++i) {
            const Image old = overlay_reference::arrange(raster.data(), stride, 360, height, true, false,
                    options, 1920, 1080);
            assert(!old.pixels.empty());
        }
        count_allocations = false;
        const size_t old_allocations = allocation_count;
        allocation_count = 0;
        count_allocations = true;
        for (int i = 0; i < 100; ++i)
            arrange(repeated, raster.data(), stride, 360, height, true, false, options, 1920, 1080);
        count_allocations = false;
        assert(old_allocations > 0 && allocation_count == 0);
        std::printf("overlay rows=%d horizontal=%d: old=%zu, reused=%zu allocations / 100 frames\n",
                (height - 10) / 20, horizontal, old_allocations, allocation_count);
    }
    arrange(image, raster.data(), stride, 360, 250, true, false, {5, 2, 1, 40}, 1920, 1080);
    const auto pixel_capacity = image.pixels.capacity(), part_capacity = image.parts.capacity();
    allocation_count = 0;
    count_allocations = true;
    for (int i = 0; i < 100; ++i) {
        arrange(image, raster.data(), stride, 64, 50, true, false, {0, 0, i % 2, i % 101}, 100, 70);
        arrange(image, nullptr, 0, 0, 0, false, false, {}, 1920, 1080);
        assert(image.pixels.empty() && image.parts.empty());
        assert(image.x == 0 && image.y == 0 && image.width == 0 && image.height == 0);
    }
    count_allocations = false;
    assert(allocation_count == 0 && image.pixels.capacity() == pixel_capacity && image.parts.capacity() == part_capacity);
    std::printf("overlay: %zu pixel comparisons; layout/invalid transitions reuse capacity\n", cases);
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
    overlay_reuse_test();
#endif
#if __has_include("hud_probe/hud_probe.h")
    probe_test();
#endif
}
