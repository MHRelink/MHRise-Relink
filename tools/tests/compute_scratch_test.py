"""Check production compute scratch reuse and descriptor pointers with a host SDK."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    source = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    dispatch = source[source.index("void Executor::dispatch("):source.index("PicturePath Executor::blit(")]
    texture_start = dispatch.index("    static std::vector<BoundImage> textures;")
    texture_end = dispatch.index("    const ProgramStage* stages[", texture_start)
    scratch_start = dispatch.index("    static std::vector<VkWriteDescriptorSet> writes;")
    scratch_end = dispatch.index("    const VkPhysicalDeviceLimits& limits", scratch_start)
    buffer_start = dispatch.index("        VkWriteDescriptorSet w{", scratch_end)
    buffer_end = dispatch.index("    }\n    for (BoundImage& b : textures)", buffer_start)
    image_start = buffer_end + len("    }\n")
    image_end = dispatch.index("    vkUpdateDescriptorSets(", image_start)
    for name in ("textures", "writes", "buffers", "images"):
        assert f"{name}.clear();" in dispatch
    assert "    std::vector<Writeback> writebacks;" in dispatch
    assert "    std::vector<ReadInput> read_inputs;" in dispatch
    assert source.count("                dispatch(v);") == 1
    run = source[source.index("bool Executor::run("):source.index("void Executor::read_flags()")]
    assert "std::lock_guard lock(g_mutex);" in run
    method = r'''
    bool @NAME@(const ProgramStage* cs, uint64_t generation, bool fail_image = false) {
        generation_ = generation;
        fail_image_ = fail_image;
        auto skipped = [](const char*) { return false; };
@TEXTURES@
        const uint64_t set = 7;
@SCRATCH@
        for (const Resource& r : cs->shader.resources) {
            if (r.kind != Resource::UniformBuffer && r.kind != Resource::StorageBuffer) continue;
            buffers.push_back({generation * 10000 + r.binding, r.binding * 256, 64 + r.binding});
@BUFFER_WRITE@
        }
@IMAGES@
        size_t bi = 0, ii = 0, wi = 0;
        for (const auto& w : writes) {
            assert(w.dstSet == set && w.descriptorCount == 1);
            if (w.pBufferInfo) {
                assert(w.pBufferInfo == buffers.data() + bi++ && !w.pImageInfo);
                assert(w.pBufferInfo->buffer == generation * 10000 + w.dstBinding);
                assert(w.pBufferInfo->offset == w.dstBinding * 256 && w.pBufferInfo->range == 64 + w.dstBinding);
            } else {
                assert(w.pImageInfo == images.data() + ii++);
                assert(w.pImageInfo->imageView == generation * 10000 + w.dstBinding);
                assert(w.pImageInfo->imageLayout == VK_IMAGE_LAYOUT_GENERAL);
                assert(w.pImageInfo->sampler == (w.descriptorType == VK_DESCRIPTOR_TYPE_STORAGE_IMAGE ? 0 : generation * 1000 + w.dstBinding));
            }
            ++wi;
        }
        const auto expected_buffers = std::count_if(cs->shader.resources.begin(), cs->shader.resources.end(), [](const Resource& r) {
            return r.kind == Resource::UniformBuffer || r.kind == Resource::StorageBuffer;
        });
        const auto expected_images = std::count_if(cs->shader.resources.begin(), cs->shader.resources.end(), [](const Resource& r) {
            return (r.kind == Resource::Texture || r.kind == Resource::Image) && !r.set;
        });
        assert(bi == size_t(expected_buffers) && ii == size_t(expected_images) && wi == bi + ii);
        assert(textures.size() == ii && images.size() == ii && buffers.size() == bi);
        return true;
    }
'''
    method = (method.replace("@TEXTURES@", dispatch[texture_start:texture_end])
              .replace("@SCRATCH@", dispatch[scratch_start:scratch_end])
              .replace("@BUFFER_WRITE@", dispatch[buffer_start:buffer_end])
              .replace("@IMAGES@", dispatch[image_start:image_end]))
    methods = method.replace("@NAME@", "dispatch_reuse") + method.replace("@NAME@", "dispatch_fresh").replace("static std::vector<", "std::vector<")
    harness = r'''
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <new>
#include <vector>
static bool count_allocations = false;
static uint64_t allocations = 0;
void* operator new(size_t size) {
    if (count_allocations) ++allocations;
    if (void* p = std::malloc(size ? size : 1)) return p;
    throw std::bad_alloc();
}
void operator delete(void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }
using VkImageView = uint64_t;
constexpr uint64_t VK_NULL_HANDLE = 0;
constexpr uint32_t VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET = 1, VK_IMAGE_LAYOUT_GENERAL = 2;
constexpr uint32_t VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER = 3, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER = 4;
constexpr uint32_t VK_DESCRIPTOR_TYPE_STORAGE_IMAGE = 5, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER = 6;
constexpr uint32_t VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT = 1, VK_ACCESS_UNIFORM_READ_BIT = 2, VK_ACCESS_SHADER_READ_BIT = 4, VK_ACCESS_SHADER_WRITE_BIT = 8;
struct VkDescriptorBufferInfo { uint64_t buffer, offset, range; };
struct VkDescriptorImageInfo { uint64_t sampler, imageView; uint32_t imageLayout; };
struct VkWriteDescriptorSet {
    uint32_t sType;
    uint64_t dstSet = 0;
    uint32_t dstBinding = 0, descriptorCount = 0, descriptorType = 0;
    const VkDescriptorImageInfo* pImageInfo = nullptr;
    const VkDescriptorBufferInfo* pBufferInfo = nullptr;
};
struct AccessScope { uint32_t stage, access; };
enum class Stage { Compute };
enum class ViewUse { Sampled };
struct Resource {
    enum Kind { UniformBuffer, StorageBuffer, Texture, Image };
    Kind kind;
    uint32_t binding, set = 0, texture_type = 0;
    bool is_written = false;
};
struct Texture { uint64_t image = 0; };
struct BoundImage {
    const Resource* r;
    Stage stage;
    Texture* tex = nullptr;
    int view = 0;
    Texture* storage_target = nullptr;
    uint64_t smp = 0;
};
struct ProgramStage { struct { std::vector<Resource> resources; } shader; };
bool shader_writes_storage(const Resource& r) { return r.is_written; }
struct Executor {
    std::array<Texture, 128> textures_;
    uint64_t generation_ = 0;
    bool fail_image_ = false;
    bool prepare_shader_image(const ProgramStage&, BoundImage& b) {
        if (fail_image_) return false;
        textures_[b.r->binding].image = generation_ * 10000 + b.r->binding;
        b.tex = &textures_[b.r->binding];
        b.smp = generation_ * 1000 + b.r->binding;
        return true;
    }
    uint64_t sampler(uint64_t sample) { return sample; }
    VkImageView storage_view(Texture* t, int, uint32_t, Texture*& target) { target = t; return t->image; }
    VkImageView view(Texture& t, int, ViewUse) { return t.image; }
    VkImageView dummy_view(uint32_t) { return 0; }
@METHODS@
};
ProgramStage program(uint32_t count) {
    ProgramStage stage;
    for (uint32_t i = 0; i < count; ++i) {
        Resource r{static_cast<Resource::Kind>(i % 4), i + 1};
        r.set = (r.kind == Resource::Texture && i % 8 == 2) ? 1 : 0;
        r.is_written = r.kind == Resource::StorageBuffer || r.kind == Resource::Image;
        stage.shader.resources.push_back(r);
    }
    return stage;
}
int main() {
    Executor e;
    const auto small = program(8), large = program(48), larger = program(80), empty = program(0);
    assert(e.dispatch_reuse(&small, 1));
    assert(e.dispatch_reuse(&large, 2));
    assert(e.dispatch_reuse(&small, 3));
    assert(e.dispatch_reuse(&larger, 4));
    assert(e.dispatch_reuse(&empty, 5));
    assert(!e.dispatch_reuse(&large, 6, true));
    assert(e.dispatch_reuse(&small, 7));
    uint64_t before = allocations;
    count_allocations = true;
    for (uint64_t i = 0; i < 200; ++i) assert(e.dispatch_reuse(i % 2 ? &small : &large, i + 10));
    count_allocations = false;
    const auto reused = allocations - before;
    assert(reused == 0);
    before = allocations;
    count_allocations = true;
    for (uint64_t i = 0; i < 200; ++i) assert(e.dispatch_fresh(i % 2 ? &small : &large, i + 10));
    count_allocations = false;
    const auto fresh = allocations - before;
    assert(fresh > 0);
    std::cout << "Production compute scratch checks passed: smaller/larger/empty shaders, fresh dispatch contents, buffer/image pointer stability, and recovery after an early image failure.\n";
    std::cout << "200 alternating 8/48-resource host dispatches after warmup: fresh scratch allocations " << fresh << " -> " << reused << " with reused capacity.\n";
}
'''.replace("@METHODS@", methods)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("D:/Temp/Codex/rise-compute-scratch-test")
    if os.name == "nt" and output.resolve().drive.upper() != "D:":
        raise SystemExit("Test output must stay on D:.")
    output.mkdir(parents=True, exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    test = run_dir / "compute_scratch_test.cpp"
    test.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run_dir / ("compute_scratch_test.exe" if os.name == "nt" else "compute_scratch_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", "/D_ITERATOR_DEBUG_LEVEL=0", str(test), f"/Fo{run_dir}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(test), "-o", str(executable)])
    subprocess.run(command, cwd=run_dir, check=True)
    subprocess.run([str(executable)], cwd=run_dir, check=True)


if __name__ == "__main__":
    main()
