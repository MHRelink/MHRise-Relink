#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <utility>
#include <vector>

namespace nvn::executor139 {

// Mirrors can nest. An earlier, larger mirror can straddle any number of small neighbours.
template<class Mirrors, class Visit>
void visit_mirrors(Mirrors& mirrors, uint64_t address, uint64_t size, Visit visit) {
    if (!size) return;
    for (auto& [base, mirror] : mirrors) {
        if (base >= address && base - address >= size) break;
        if (mirror.size && (base >= address || address - base < mirror.size)) visit(mirror);
    }
}

// A page hash describes guest memory only. When an overlay disappears the page can still
// hash identically while the mirror contains bytes copied from the old GPU allocation.
template<class Mirror>
void forget_overlay(Mirror& mirror, uint64_t address) {
    for (const auto& [start, revision] : mirror.gpu_parts) {
        if (start != address) continue;
        mirror.checked = 0;
        mirror.pages.clear();
        break;
    }
}

struct MirrorPart {
    uint64_t address;
    uint64_t size;
    uint64_t revision;
    uint64_t source_offset;
    bool written;
};

struct MirrorCopy {
    size_t source_index;
    uint64_t source_offset;
    uint64_t destination_offset;
    uint64_t size;
    bool operator==(const MirrorCopy&) const = default;
};

inline std::vector<MirrorCopy> mirror_gpu_copy_regions(
    uint64_t base, uint64_t size, const std::vector<MirrorPart>& parts,
    std::vector<std::pair<uint64_t, uint64_t>>& previous, bool cpu_copied) {
    std::vector<std::pair<uint64_t, uint64_t>> current;
    current.reserve(parts.size());
    if (size && base <= std::numeric_limits<uint64_t>::max() - size) {
        for (const MirrorPart& part : parts)
            if (part.written && part.size && part.address < base + size &&
                part.address <= std::numeric_limits<uint64_t>::max() - part.size && part.address + part.size > base &&
                part.source_offset <= std::numeric_limits<uint64_t>::max() - part.size)
                current.emplace_back(part.address, part.revision);
    }

    const auto unchanged = [&](const MirrorPart& part) {
        return std::find(previous.begin(), previous.end(), std::pair{part.address, part.revision}) != previous.end();
    };
    std::vector<MirrorCopy> copies;
    if (!current.empty() && (cpu_copied || current != previous)) {
        copies.reserve(current.size());
        for (size_t i = 0; i < parts.size(); ++i) {
            const MirrorPart& part = parts[i];
            if (!part.written || !part.size || part.address > std::numeric_limits<uint64_t>::max() - part.size ||
                part.source_offset > std::numeric_limits<uint64_t>::max() - part.size ||
                (!cpu_copied && unchanged(part)))
                continue;
            const uint64_t from = std::max(base, part.address);
            const uint64_t to = std::min(base + size, part.address + part.size);
            if (to > from)
                copies.push_back({i, part.source_offset + (from - part.address), from - base, to - from});
        }
    }
    previous = std::move(current);
    return copies;
}

}  // namespace nvn::executor139
