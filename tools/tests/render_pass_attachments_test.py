"""Compare production attachment/key fragments with their former vector path."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    start = production.index("bool Executor::ensure_render_pass(")
    attachment_start = production.index("    VkFormat formats[8] = {};", start)
    attachment_end = production.index("    // El de LOAD/STORE:", attachment_start)
    attachments = production[attachment_start:attachment_end]
    key_start = production.index("    std::string fb_key;", attachment_end)
    key_end = production.index("    VkFramebuffer fb;", key_start)
    info_start = production.index("        fi.renderPass = rp;", key_end)
    info_end = production.index("        VkResult fb_result;", info_start)
    count_start = production.index("    const uint32_t n =", info_end)
    count_end = production.index("\n", count_start)
    reader_start = production.index("        bool uses = false;", production.index("void Executor::reap_retired()"))
    reader_end = production.index("        if (!uses)", reader_start)
    key_of_start = production.index("template <typename T>\nstd::string key_of(")
    key_of_end = production.index("\n}", key_of_start) + 2
    current = (attachments + "    const VkRenderPass rp = 0x1234;\n" + production[key_start:key_end]
               + "    VkFramebufferCreateInfo fi{};\n" + production[info_start:info_end]
               + production[count_start:count_end])
    assert "VkImageView views[9];\n    uint32_t view_count = 0;" in current
    # Keep the former vector operations and binary key expression as the reference.
    legacy = current.replace("VkImageView views[9];\n    uint32_t view_count = 0;", "std::vector<VkImageView> views;")
    legacy = legacy.replace("views[view_count++] = iv;", "views.push_back(iv);")
    legacy = legacy.replace(production[key_start:key_end], r'''
    std::string fb_key = key_of(rp) + std::string(reinterpret_cast<const char*>(views.data()), views.size() * sizeof(VkImageView)) +
                         key_of(width) + key_of(height);
''').replace("fi.pAttachments = views;", "fi.pAttachments = views.data();")
    legacy = legacy.replace("view_count", "static_cast<uint32_t>(views.size())")
    # Poison every unused stack slot: neither the key nor its consumer may expose them.
    current = current.replace("VkImageView views[9];", "VkImageView views[9]; std::fill_n(views, 9, UINT64_C(0xfeedfeedfeedfeed));")

    harness = r'''
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <iostream>
#include <new>
#include <string>
#include <vector>
static bool tracking;
static size_t allocations;
void* operator new(size_t bytes) { if (tracking) ++allocations; if (auto p = std::malloc(bytes)) return p; throw std::bad_alloc(); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }
using VkImageView = uint64_t;
using VkRenderPass = uint64_t;
using VkFormat = uint32_t;
using VkSampleCountFlagBits = uint32_t;
constexpr uint32_t VK_FORMAT_UNDEFINED = 0, VK_SAMPLE_COUNT_1_BIT = 1;
constexpr int kTargetCube = 3, kTargetCubeArray = 4;
#define NVN_LOG(...) ((void)0)
struct TextureViewDesc { uint32_t mip{}; };
struct ImageViewSpec { VkFormat format{}; struct { uint32_t baseMipLevel{}; } range; };
struct Texture {
    struct { int target = 2, samples = 1; } desc;
    VkImageView handle{};
    uint32_t width = 1024, height = 512;
    bool ready = true, has_view = true;
};
struct Extent { uint32_t width, height; };
Extent mip_extent(const Texture& t, uint32_t mip) { return {std::max(1u, t.width >> mip), std::max(1u, t.height >> mip)}; }
struct ProgramStage { uint64_t print; };
enum class Stage { Fragment };
enum class ViewUse { Attachment };
void note_cube_write(Texture&, const TextureViewDesc&, const char*, void*, uint64_t, int) {}
namespace cmd { struct SetRenderTargets { int count{}; Texture* colors[8]{}; TextureViewDesc color_views[8]{}; Texture* depth{}; TextureViewDesc depth_view{}; }; }
struct VkFramebufferCreateInfo { VkRenderPass renderPass; uint32_t attachmentCount; const VkImageView* pAttachments; uint32_t width, height, layers; };
@KEY_OF@
struct Result {
    std::string key;
    std::array<VkImageView, 9> views{};
    std::array<Texture*, 9> targets{};
    std::array<int, 9> slots{};
    std::array<uint32_t, 9> mips{};
    std::array<VkFormat, 8> formats{};
    uint32_t count{}, width{}, height{}, samples{}, depth{};
    bool operator==(const Result&) const = default;
};
struct Fixture {
    struct { ProgramStage* stages[1]{}; } st_;
    int cmd_ = 1, frame_ = 1, ensures{}, lookups{};
    std::vector<Texture*> frame_targets_;
    Result result;
    Fixture() { frame_targets_.reserve(9); result.key.reserve(88); }
    void reset() { result.key.clear(); result.count = 0; frame_targets_.clear(); ensures = lookups = 0; }
    bool ensure_image(Texture& t, int) { ++ensures; return t.ready; }
    VkImageView view(Texture& t, const TextureViewDesc& v, ViewUse, ImageViewSpec* spec) {
        ++lookups; *spec = {7, {v.mip}}; return t.has_view ? t.handle + v.mip : 0;
    }
};
#define SAVE_RESULT \
    assert(fi.layers == 1 && fi.attachmentCount == n); \
    result.key = fb_key; result.count = n; result.width = fi.width; result.height = fi.height; \
    result.samples = samples; result.depth = depth; std::copy_n(formats, 8, result.formats.begin()); \
    for (uint32_t i = 0; i < n; ++i) { result.views[i] = fi.pAttachments[i]; result.targets[i] = targets[i]; result.slots[i] = slots[i]; result.mips[i] = target_specs[i].range.baseMipLevel; } \
    return true;
struct Current : Fixture { bool prepare(const cmd::SetRenderTargets& rt) { @CURRENT@ SAVE_RESULT } };
struct Legacy : Fixture { bool prepare(const cmd::SetRenderTargets& rt) { @LEGACY@ SAVE_RESULT } };
bool key_uses(const std::string& key, VkImageView handle) {
    struct { VkImageView handle; size_t count(VkImageView v) const { return v == handle; } } dead{handle};
@READER@
    return uses;
}
int main() {
    std::array<Texture, 9> textures;
    for (size_t i = 0; i < textures.size(); ++i) textures[i].handle = 100 + i * 16;
    Current current; Legacy legacy;
    auto check = [&](const cmd::SetRenderTargets& rt, bool expected, std::initializer_list<int> slots) {
        current.reset(); legacy.reset();
        assert(current.prepare(rt) == expected && legacy.prepare(rt) == expected);
        assert(current.result == legacy.result && current.frame_targets_ == legacy.frame_targets_);
        assert(current.ensures == legacy.ensures && current.lookups == legacy.lookups);
        if (!expected) { assert(current.result.key.empty()); return; }
        const auto& r = current.result;
        assert(r.count == slots.size() && std::equal(slots.begin(), slots.end(), r.slots.begin()));
        assert(r.key.size() == sizeof(VkRenderPass) + r.count * sizeof(VkImageView) + 2 * sizeof(uint32_t));
        assert(!key_uses(r.key, UINT64_C(0xfeedfeedfeedfeed)));
        for (uint32_t i = 0; i < r.count; ++i) assert(key_uses(r.key, r.views[i]));
        uint64_t extent_bytes; std::memcpy(&extent_bytes, r.key.data() + r.key.size() - 8, 8);
        assert(!key_uses(r.key, extent_bytes));
    };
    cmd::SetRenderTargets rt{};
    check(rt, false, {}); rt.count = 8; check(rt, false, {});
    rt = {}; rt.depth = &textures[8]; check(rt, true, {-1});
    rt = {}; rt.count = 1; rt.colors[0] = &textures[0]; check(rt, true, {0});
    rt = {}; rt.count = 8; rt.colors[1] = &textures[1]; rt.colors[7] = &textures[7]; rt.depth = &textures[8];
    rt.color_views[7].mip = 2; check(rt, true, {1, 7, -1});
    assert(current.result.width == 256 && current.result.height == 128);
    for (int i = 0; i < 8; ++i) rt.colors[i] = &textures[i];
    check(rt, true, {0, 1, 2, 3, 4, 5, 6, 7, -1});
    for (int failed : {0, 4, 8}) {
        textures[failed].ready = false; check(rt, false, {}); textures[failed].ready = true;
        textures[failed].has_view = false; check(rt, false, {}); textures[failed].has_view = true;
        textures[failed].desc.samples = 4; check(rt, false, {}); textures[failed].desc.samples = 1;
    }
    for (int count : {1, 3, 9}) {
        rt = {}; rt.count = std::min(count, 8); if (count == 9) rt.depth = &textures[8];
        for (int i = 0; i < rt.count; ++i) rt.colors[i] = &textures[i];
        auto measure = [&](auto& fixture) {
            allocations = 0; tracking = true;
            for (int i = 0; i < 100; ++i) { fixture.reset(); assert(fixture.prepare(rt)); }
            tracking = false; return allocations;
        };
        const size_t old_count = measure(legacy), new_count = measure(current);
        assert(new_count < old_count);
        std::cout << count << " attachments: host allocations per 100 preparations " << old_count << " -> " << new_count << '\n';
    }
    std::cout << "Production attachment/key checks passed: depth-only, sparse slots, 9 attachments, empty/failed additions, sample mismatch and retired-view reader boundaries.\n";
}
'''
    harness = (harness.replace("@KEY_OF@", production[key_of_start:key_of_end])
               .replace("@CURRENT@", current).replace("@LEGACY@", legacy)
               .replace("@READER@", production[reader_start:reader_end]))
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-render-pass-attachments-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "render_pass_attachments_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("render_pass_attachments_test.exe" if os.name == "nt" else "render_pass_attachments_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
