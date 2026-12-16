// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <array>
#include <cstdio>
#include <cstdint>
#include <cstring>
#include <istream>
#include <string>
#include <utility>
#include <vector>

#include <sys/stat.h>
#include <unistd.h>

namespace nvn::shader_pack {

constexpr uint32_t kControlBytes = 0x880, kWarmMin = 8 * 1024;
struct Shader {
    uint64_t print = 0, offset = 0;
    uint32_t stage = 0, size = 0;
    // source: 0 = RSPK pack, 1 = RSPJ runtime journal. offset always points to
    // the control bytes; record_offset and payload_hash identify journal frames.
    uint8_t source = 0;
    uint64_t record_offset = 0, payload_hash = 0;
};

inline bool pread_exact(int fd, void* data, size_t size, uint64_t offset) {
    auto* out = static_cast<uint8_t*>(data);
    while (size) {
        const ssize_t n = pread(fd, out, size, static_cast<off_t>(offset));
        if (n <= 0) return false;
        out += n;
        size -= static_cast<size_t>(n);
        offset += static_cast<uint64_t>(n);
    }
    return true;
}

inline uint32_t le32(const uint8_t* p) {
    return uint32_t(p[0]) | (uint32_t(p[1]) << 8) | (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24);
}

inline uint64_t le64(const uint8_t* p) {
    return uint64_t(le32(p)) | (uint64_t(le32(p + 4)) << 32);
}

// The Android importer atomically renames packs. Identity is taken from the
// already-open descriptor, so replacing the path during this process cannot
// attach old resume records to the new pack.
inline std::string identity(int fd, bool include_size = true) {
    struct stat st {};
    if (fd < 0 || fstat(fd, &st) != 0) return {};
#if defined(__ANDROID__) || defined(__linux__)
    const long nsec = st.st_mtim.tv_nsec;
#else
    const long nsec = 0;
#endif
    char value[160];
    if (include_size)
        snprintf(value, sizeof(value), "%llu:%llu:%llu:%lld:%ld", (unsigned long long)st.st_dev,
                 (unsigned long long)st.st_ino, (unsigned long long)st.st_size, (long long)st.st_mtime, nsec);
    else
        snprintf(value, sizeof(value), "%llu:%llu", (unsigned long long)st.st_dev, (unsigned long long)st.st_ino);
    return value;
}

inline bool read_fd(int fd, std::vector<Shader>& shaders) {
    shaders.clear();
    struct stat st {};
    if (fd < 0 || fstat(fd, &st) != 0 || st.st_size < 12 || st.st_size > (off_t(1) << 30)) return false;
    const uint64_t end = static_cast<uint64_t>(st.st_size);
    uint8_t header[12]{};
    if (!pread_exact(fd, header, sizeof(header), 0) || le32(header) != 0x4b505352 || le32(header + 4) != 1)
        return false;
    const uint32_t count = le32(header + 8);
    if (!count || count > (end - 12) / (16 + kControlBytes)) return false;

    uint64_t at = 12;
    std::vector<Shader> found;
    found.reserve(count);
    for (uint32_t n = 0; n < count; ++n) {
        uint8_t meta[16]{};
        if (at > end || end - at < sizeof(meta) || !pread_exact(fd, meta, sizeof(meta), at)) return false;
        Shader s;
        s.print = le64(meta);
        s.stage = le32(meta + 8);
        s.size = le32(meta + 12);
        s.record_offset = at;
        s.offset = at + sizeof(meta);
        if (!s.print || s.stage > 5 || !s.size || s.size > (16u << 20) || s.offset > end ||
            end - s.offset < uint64_t(kControlBytes) + s.size)
            return false;
        std::array<uint8_t, kControlBytes> control{};
        if (!pread_exact(fd, control.data(), control.size(), s.offset)) return false;
        const uint32_t magic = le32(control.data());
        const uint32_t stage = le32(control.data() + 0x714);
        const uint32_t begin = le32(control.data() + 0x700);
        const uint32_t constants_end = le32(control.data() + 0x704);
        if (magic != 0x98761234 || stage != s.stage || !begin || begin > s.size ||
            (constants_end && (constants_end < begin || constants_end > s.size)))
            return false;
        found.push_back(s);
        at = s.offset + kControlBytes + s.size;
    }
    if (at != end) return false;
    shaders = std::move(found);
    return true;
}

inline bool read_record_fd(int fd, const Shader& shader, std::vector<uint8_t>& control, std::vector<uint8_t>& code,
                           size_t extra_code = 0) {
    if (shader.size > (16u << 20) || extra_code > (1u << 20)) return false;
    control.resize(kControlBytes);
    code.assign(size_t(shader.size) + extra_code, 0);
    return pread_exact(fd, control.data(), control.size(), shader.offset) &&
           pread_exact(fd, code.data(), shader.size, shader.offset + kControlBytes);
}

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
