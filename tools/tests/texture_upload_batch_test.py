"""Run production texture upload grouping/barriers against a fake Vulkan recorder."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    upload = production.index("void Executor::upload(Texture& t)")
    start = production.index("    if (!regions.empty()) {", upload)
    end = production.index("    t.level_hash_image = t.image;", start)
    current = production[start:end]
    allocation = "    std::vector<VkBufferImageCopy> batch;\n    batch.reserve(regions.size());\n"
    assert current.count(allocation) == 1 and current.count("        batch.clear();") == 1
    assert current.count("vkCmdPipelineBarrier(") == 2
    legacy = current.replace(allocation, "").replace("        batch.clear();", "        std::vector<VkBufferImageCopy> batch;")
    harness = r'''
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <new>
#include <vector>
static bool tracking;
static size_t allocations;
void* operator new(size_t bytes) { if (tracking) ++allocations; if (auto p = std::malloc(bytes)) return p; throw std::bad_alloc(); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }
using VkBuffer = uint64_t;
constexpr uint32_t VK_STRUCTURE_TYPE_MEMORY_BARRIER = 1, VK_IMAGE_LAYOUT_GENERAL = 2;
constexpr uint32_t VK_ACCESS_MEMORY_WRITE_BIT = 1, VK_ACCESS_MEMORY_READ_BIT = 2;
constexpr uint32_t VK_ACCESS_TRANSFER_READ_BIT = 4, VK_ACCESS_TRANSFER_WRITE_BIT = 8;
constexpr uint32_t VK_PIPELINE_STAGE_ALL_COMMANDS_BIT = 16, VK_PIPELINE_STAGE_TRANSFER_BIT = 32;
struct VkMemoryBarrier { uint32_t sType; const void* pNext{}; uint32_t srcAccessMask{}, dstAccessMask{}; };
struct VkBufferImageCopy {
    uint64_t bufferOffset;
    uint32_t bufferRowLength, bufferImageHeight;
    std::array<uint32_t, 4> imageSubresource;
    std::array<int32_t, 3> imageOffset;
    std::array<uint32_t, 3> imageExtent;
    bool operator==(const VkBufferImageCopy&) const = default;
};
using Regions = std::vector<std::pair<VkBuffer, VkBufferImageCopy>>;
struct Event {
    uint32_t kind{}, src_stage{}, dst_stage{}, src_access{}, dst_access{}, layout{}, count{};
    uint64_t source{}, image{};
    std::array<VkBufferImageCopy, 16> copies{};
    bool operator==(const Event&) const = default;
};
struct Record {
    size_t used{}, work{};
    std::array<Event, 18> events{};
    Event& next() { assert(used < events.size()); return events[used++]; }
    bool operator==(const Record&) const = default;
};
Record* active;
void vkCmdPipelineBarrier(int cmd, uint32_t src, uint32_t dst, uint32_t flags, uint32_t count,
                          const VkMemoryBarrier* barrier, uint32_t buffers, const void* buffer_barriers,
                          uint32_t images, const void* image_barriers) {
    assert(cmd == 7 && !flags && count == 1 && !buffers && !buffer_barriers && !images && !image_barriers);
    assert(barrier->sType == VK_STRUCTURE_TYPE_MEMORY_BARRIER && !barrier->pNext);
    auto& event = active->next();
    event.kind = 1; event.src_stage = src; event.dst_stage = dst;
    event.src_access = barrier->srcAccessMask; event.dst_access = barrier->dstAccessMask;
}
void vkCmdCopyBufferToImage(int cmd, VkBuffer source, uint64_t image, uint32_t layout, uint32_t count,
                            const VkBufferImageCopy* copies) {
    assert(cmd == 7 && count && count <= 16 && copies);
    auto& event = active->next();
    event.kind = 2; event.source = source; event.image = image; event.layout = layout; event.count = count;
    std::copy_n(copies, count, event.copies.begin());
}
struct Fixture {
    int cmd_ = 7;
    struct { uint64_t image = 99; } t;
    Record record;
    void note_gpu_work() { ++record.work; }
    void current(const Regions& regions) { @CURRENT@ }
    void legacy(const Regions& regions) { @LEGACY@ }
    size_t run(const Regions& regions, bool optimized) {
        record = {}; active = &record; allocations = 0; tracking = true;
        if (optimized) current(regions); else legacy(regions);
        tracking = false; return allocations;
    }
};
int main() {
    auto check = [](const char* name, std::initializer_list<VkBuffer> sources) {
        Regions regions;
        for (VkBuffer source : sources) {
            const uint32_t i = static_cast<uint32_t>(regions.size());
            regions.push_back({source, {1024 + uint64_t{i} * 64, 11 + i, 17 + i,
                               {1, i, i + 3, i + 1}, {-int32_t(i), int32_t(i + 1), int32_t(i + 2)}, {31 + i, 41 + i, i + 1}}});
        }
        Fixture old_path, new_path;
        const size_t old_count = old_path.run(regions, false), new_count = new_path.run(regions, true);
        const auto& result = new_path.record;
        assert(old_path.record == result && new_count == (regions.empty() ? 0 : 1) && new_count <= old_count);
        if (regions.empty()) { assert(result.used == 0 && result.work == 0); }
        else {
            const auto& before = result.events[0]; const auto& after = result.events[result.used - 1];
            assert(before.kind == 1 && before.src_stage == VK_PIPELINE_STAGE_ALL_COMMANDS_BIT && before.dst_stage == VK_PIPELINE_STAGE_TRANSFER_BIT);
            assert(before.src_access == VK_ACCESS_MEMORY_WRITE_BIT && before.dst_access == (VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT));
            assert(after.kind == 1 && after.src_stage == VK_PIPELINE_STAGE_TRANSFER_BIT && after.dst_stage == VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
            assert(after.src_access == VK_ACCESS_TRANSFER_WRITE_BIT && after.dst_access == (VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT));
            assert(result.work == result.used - 2);
            size_t index = 0;
            for (size_t k = 1; k + 1 < result.used; ++k) {
                const auto& event = result.events[k];
                assert(event.kind == 2 && event.source == regions[index].first && event.image == 99 && event.layout == VK_IMAGE_LAYOUT_GENERAL);
                for (uint32_t i = 0; i < event.count; ++i, ++index)
                    assert(index < regions.size() && event.source == regions[index].first && event.copies[i] == regions[index].second);
                assert(index == regions.size() || regions[index].first != event.source);
            }
            assert(index == regions.size());
        }
        std::cout << name << ": host allocations " << old_count << " -> " << new_count << '\n';
    };
    check("empty", {});
    check("single region", {11});
    check("same source, seven regions", {11, 11, 11, 11, 11, 11, 11});
    check("alternating sources", {11, 22, 11, 22, 11, 22, 11});
    check("interrupted same source", {11, 11, 22, 22, 11, 11});
    std::cout << "Production upload grouping checks passed: copy order/content, contiguous groups, both barriers and at most one batch allocation.\n";
}
'''
    harness = harness.replace("@CURRENT@", current).replace("@LEGACY@", legacy)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-texture-upload-batch-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "texture_upload_batch_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("texture_upload_batch_test.exe" if os.name == "nt" else "texture_upload_batch_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
