#pragma once
#include <algorithm>
#include <cstdint>
#include <cstdlib>
#include <memory>
#include <string>
#include <vector>

namespace nvn::performance_hud {

struct Settings { int position = 0, size = 1, horizontal = 0, opacity = 100; };

inline int integer(const std::string& text, int low, int high, int fallback) {
    char* end = nullptr;
    const long value = std::strtol(text.c_str(), &end, 10);
    if (end == text.c_str() || *end || value < low || value > high) return fallback;
    return static_cast<int>(value);
}

template<class Values> Settings settings(const Values& values) {
    const auto get = [&](const char* name, int high, int fallback) {
        const auto it = values.find(name);
        return it == values.end() ? fallback : integer(it->second, 0, high, fallback);
    };
    return {get("hud_pos", 5, 0), get("hud_size", 2, 1),
            get("hud_horizontal", 1, 0), get("hud_opacity", 100, 100)};
}

struct Image {
    struct Part { int sx, sy, sw, sh, dx, dy; };
    int x = 0, y = 0, width = 0, height = 0;
    std::vector<uint32_t> pixels;
    std::vector<Part> parts;
};

// Reuses the original glyph raster and metric text; only this module owns its presentation.
inline void arrange(Image& out, const uint32_t* source, int stride, int width, int height, bool stats,
                     bool bgra, Settings options, int screen_width, int screen_height) {
    out.x = out.y = out.width = out.height = 0;
    out.pixels.clear();
    out.parts.clear();
    if (!source || width <= 0 || height <= 0 || stride < width || screen_width <= 16 || screen_height <= 16)
        return;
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
    if (stats && options.horizontal) {
        const int pad = 4 * scale, line = 10 * scale;
        int x = pad, y = pad, right = 0;
        const int count = (height - 10) / 20;
        if (count <= 0) return;
        for (int row = 0; row < count; ++row) {
            const int sy = 8 + row * 20;
            int last = 8;
            for (int yy = sy; yy < std::min(sy + 14, height); ++yy)
                for (int xx = 8; xx < width; ++xx)
                    if (!is_background(source[yy * stride + xx])) last = std::max(last, xx + 1);
            const int sw = std::max(2, last - 8), span = (sw * scale + 1) / 2;
            if (x > pad && x + span + pad > screen_width - 16) x = pad, y += line;
            out.parts.push_back({8, sy, sw, std::min(14, height - sy), x, y});
            right = std::max(right, x + span + pad);
            x += span + 8 * scale;
        }
        out.width = std::min(right, screen_width - 16);
        out.height = std::min(y + 7 * scale + pad, screen_height - 16);
    } else {
        out.width = std::min(width * scale / base, screen_width - 16);
        out.height = std::min(height * scale / base, screen_height - 16);
        out.parts.push_back({0, 0, width, height, 0, 0});
    }
    if (out.width <= 0 || out.height <= 0) {
        out.width = out.height = 0;
        return;
    }
    out.pixels.assign(size_t(out.width) * out.height, pixel_color(backdrop));
    for (const Image::Part& part : out.parts) {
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
}

#if defined(VK_VERSION_1_0)
// False leaves the counter in data/region for the caller's transfer instead of recording a draw.
bool record(std::shared_ptr<void>& lifetime, VkCommandBuffer cmd, VkImage image, VkExtent2D extent,
            VkFormat format, void* data, VkDeviceSize capacity, VkBufferImageCopy& region, bool stats, bool bgra);
void retire_image(VkImage image);
#endif

}  // namespace nvn::performance_hud
