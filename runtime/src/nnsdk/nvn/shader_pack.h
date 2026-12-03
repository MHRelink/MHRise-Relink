// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <array>
#include <cstdint>
#include <cstring>
#include <istream>
#include <utility>
#include <vector>

namespace nvn::shader_pack {

constexpr uint32_t kControlBytes = 0x880, kWarmMin = 8 * 1024;
struct Shader {
    uint64_t print = 0, offset = 0;
    uint32_t stage = 0, size = 0;
};

inline bool read(std::istream& file, std::vector<Shader>& shaders) {
    shaders.clear();
    file.clear();
    file.seekg(0, std::ios::end);
    const std::streamoff end = file.tellg();
    if (end < 12 || end > (std::streamoff(1) << 30)) return false;
    file.seekg(0);
    uint32_t header[3]{};
    if (!file.read(reinterpret_cast<char*>(header), sizeof header) || header[0] != 0x4b505352 ||
        header[1] != 1 || !header[2] || header[2] > uint64_t(end - std::streamoff(12)) / (16 + kControlBytes))
        return false;
    uint64_t at = 12;
    std::vector<Shader> found;
    for (uint32_t n = 0; n < header[2]; ++n) {
        Shader s;
        uint32_t meta[2]{};
        file.seekg(static_cast<std::streamoff>(at));
        if (!file.read(reinterpret_cast<char*>(&s.print), 8) ||
            !file.read(reinterpret_cast<char*>(meta), sizeof meta)) return false;
        s.stage = meta[0], s.size = meta[1], s.offset = at + 16;
        if (!s.print || s.stage > 5 || !s.size || s.size > (16u << 20) ||
            s.offset + kControlBytes + s.size > uint64_t(end)) return false;
        std::array<uint8_t, kControlBytes> control{};
        if (!file.read(reinterpret_cast<char*>(control.data()), control.size())) return false;
        uint32_t magic = 0, stage = 0, begin = 0, constants_end = 0;
        std::memcpy(&magic, control.data(), 4);
        std::memcpy(&stage, control.data() + 0x714, 4);
        std::memcpy(&begin, control.data() + 0x700, 4);
        std::memcpy(&constants_end, control.data() + 0x704, 4);
        if (magic != 0x98761234 || stage != s.stage || !begin || begin > s.size ||
            (constants_end && (constants_end < begin || constants_end > s.size))) return false;
        found.push_back(s);
        at = s.offset + kControlBytes + s.size;
    }
    if (at != uint64_t(end)) return false;
    shaders = std::move(found);
    return true;
}

}  // namespace nvn::shader_pack
