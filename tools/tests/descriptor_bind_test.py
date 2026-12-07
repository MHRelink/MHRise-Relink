"""Run production graphics descriptor binding/reset code against a fake Vulkan recorder."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    state_start = production.index("    VkDescriptorSet bound_set0_ =")
    state_end = production.index("    uint64_t prof_copied_bytes_", state_start)
    begin = production.index("void Executor::begin()")
    reset_start = production.index("    bound_set0_ =", begin)
    reset_end = production.index("    dynamic_valid_ =", reset_start)
    draw = production.index("void Executor::draw(const cmd::Draw& in)")
    bind_start = production.index("    // Con otro layout que el del set 0 anterior", draw)
    bind_end = production.index("    if (prof_timing_) fine_.set_bind_ns", bind_start)
    count_bind_start = production.index("        vkCmdBindDescriptorSets(cmd_, VK_PIPELINE_BIND_POINT_GRAPHICS, l.pipeline, kCountCheckSet", bind_end)
    count_bind_end = production.index(";", count_bind_start) + 1
    # These are the only other graphics bindings; both use the current draw's layout.
    graphics = [line.strip() for line in production.splitlines()
                if "vkCmdBindDescriptorSets(cmd_, VK_PIPELINE_BIND_POINT_GRAPHICS" in line]
    assert len(graphics) == 3 and all("l.pipeline," in line for line in graphics)

    harness = r'''
#include <array>
#include <cassert>
#include <cstdint>
#include <iostream>
#include <vector>
using VkDescriptorSet = uint64_t;
using VkPipelineLayout = uint64_t;
constexpr uint64_t VK_NULL_HANDLE = 0;
constexpr int VK_PIPELINE_BIND_POINT_GRAPHICS = 0, VK_PIPELINE_BIND_POINT_COMPUTE = 1;
namespace nvnshader { constexpr uint32_t kBindlessSet = 1; }
constexpr uint32_t kCountCheckSet = 2;
struct Binding { VkDescriptorSet set{}; VkPipelineLayout layout{}; std::vector<uint32_t> offsets; };
std::array<std::array<Binding, 3>, 2> bound;
std::array<std::array<uint32_t, 3>, 2> calls{};
void vkCmdBindDescriptorSets(int cmd, int point, VkPipelineLayout layout, uint32_t first, uint32_t count,
                             const VkDescriptorSet* sets, uint32_t offset_count, const uint32_t* offsets) {
    assert(cmd == 1 && point >= 0 && point < 2 && first < 3 && count == 1 && sets && *sets);
    assert(layout && (!offset_count || offsets));
    auto& state = bound[point];
    // Exact layouts are compatible; the test conservatively treats different layouts as incompatible.
    for (uint32_t i = 0; i < 3; ++i)
        if (i != first && state[i].layout != layout) state[i] = {};
    state[first] = {*sets, layout, {}};
    if (offset_count) state[first].offsets.assign(offsets, offsets + offset_count);
    ++calls[point][first];
}
struct Layout { VkPipelineLayout pipeline; };
struct Executor {
@STATE@
    int cmd_ = 1;
    bool skip_set1_ = true, prof_timing_ = true;
    struct { uint64_t set1_skipped{}; } fine_;
    void begin() {
@RESET@
    }
    void bind(VkPipelineLayout pipeline, VkDescriptorSet set, const std::vector<uint32_t>& dynamic_offsets,
              VkDescriptorSet bindless = 0) {
        const Layout l{pipeline};
@BIND@
    }
    void count_check(VkPipelineLayout pipeline, VkDescriptorSet cs) {
        const Layout l{pipeline};
@COUNT_BIND@
    }
};
int main() {
    Executor executor;
    executor.begin();
    std::vector<uint32_t> offsets{16, 32};
    executor.bind(101, 7, offsets, 10);
    assert(calls[0][0] == 1 && calls[0][1] == 1);
    assert(bound[0][0].set == 7 && bound[0][0].offsets == offsets);
    executor.bind(101, 7, offsets, 10);
    assert(calls[0][0] == 1 && calls[0][1] == 1 && executor.fine_.set1_skipped == 1);
    offsets[1] = 48;
    executor.bind(101, 7, offsets, 10);
    assert(calls[0][0] == 2 && calls[0][1] == 1 && bound[0][0].offsets == offsets);
    offsets.pop_back();
    executor.bind(101, 7, offsets, 10);
    assert(calls[0][0] == 3 && bound[0][0].offsets == offsets);
    executor.bind(101, 8, offsets, 10);
    assert(calls[0][0] == 4 && calls[0][1] == 1 && bound[0][0].set == 8);
    executor.bind(102, 8, offsets, 10);
    assert(calls[0][0] == 5 && calls[0][1] == 2 && bound[0][1].set == 10);
    assert(bound[0][0].layout == 102 && bound[0][1].layout == 102);

    executor.count_check(102, 11);
    const VkDescriptorSet compute_set = 12;
    vkCmdBindDescriptorSets(1, VK_PIPELINE_BIND_POINT_COMPUTE, 103, 0, 1, &compute_set, 0, nullptr);
    executor.bind(102, 8, offsets, 10);
    assert(calls[0][0] == 5 && calls[0][1] == 2 && calls[0][2] == 1);
    assert(bound[0][0].set == 8 && bound[0][1].set == 10 && bound[0][2].set == 11);
    assert(bound[1][0].set == compute_set);

    executor.begin();
    bound[0] = {};
    executor.bind(102, 8, offsets, 10);
    assert(calls[0][0] == 6 && calls[0][1] == 3);
    executor.bind(102, 8, {}, 10);
    assert(calls[0][0] == 7 && bound[0][0].offsets.empty());
    executor.bind(102, 8, {}, 10);
    assert(calls[0][0] == 7 && calls[0][1] == 3);
    executor.skip_set1_ = false;
    executor.bind(102, 8, {}, 10);
    assert(calls[0][0] == 7 && calls[0][1] == 4);
    executor.bind(102, 8, {});
    assert(calls[0][0] == 7 && calls[0][1] == 4);
    std::cout << "Production descriptor binding checks passed: initial, exact reuse, offset values/count, set, layout, reset, set1 invalidation, count-check and compute independence.\n";
}
'''
    harness = (harness.replace("@STATE@", production[state_start:state_end])
               .replace("@RESET@", production[reset_start:reset_end])
               .replace("@BIND@", production[bind_start:bind_end])
               .replace("@COUNT_BIND@", production[count_bind_start:count_bind_end]))
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-descriptor-bind-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "descriptor_bind_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("descriptor_bind_test.exe" if os.name == "nt" else "descriptor_bind_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
