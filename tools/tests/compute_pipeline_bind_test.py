"""Run production compute pipeline binding/reset code against a fake Vulkan recorder."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    assert "    VkPipeline bound_compute_ = VK_NULL_HANDLE;" in production
    state_start = production.index("    VkPipeline bound_graphics_ =")
    state_end = production.index("    struct DynamicState {", state_start)
    begin = production.index("void Executor::begin()")
    reset_start = production.index("    bound_graphics_ =", begin)
    reset_end = production.index("    bound_set0_ =", reset_start)
    draw = production.index("void Executor::draw(const cmd::Draw& in)")
    graphics_start = production.index("    if (p != bound_graphics_) {", draw)
    graphics_end = production.index("    prof_split(3, prof_s);", graphics_start)

    def call_from(function, pipeline):
        start = production.index(f"Executor::{function}(")
        end = production.index("\n}", start)
        body = production[start:end]
        call = f"bind_compute_pipeline({pipeline});"
        assert body.count(call) == 1, f"{function} must use the compute pipeline cache"
        return call

    calls = {"DISPATCH": call_from("dispatch", "p"),
             "ASTC": call_from("astc_gpu_encode", "astc_pipeline_"),
             "UNSWIZZLE": call_from("gpu_unswizzle", "unswizzle_pipeline_"),
             "BC": call_from("bc_gpu_decode", "bc_pipeline_")}
    compute_binds = [line.strip() for line in production.splitlines()
                     if "vkCmdBindPipeline" in line and "VK_PIPELINE_BIND_POINT_COMPUTE" in line]
    assert compute_binds == ["vkCmdBindPipeline(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);"]
    assert production.count("bind_compute_pipeline(") == 5

    harness = r'''
#include <array>
#include <cassert>
#include <cstdint>
#include <iostream>
using VkPipeline = uint64_t;
constexpr uint64_t VK_NULL_HANDLE = 0;
constexpr int VK_PIPELINE_BIND_POINT_GRAPHICS = 0, VK_PIPELINE_BIND_POINT_COMPUTE = 1;
std::array<std::array<VkPipeline, 2>, 3> bound{};
std::array<std::array<uint32_t, 2>, 3> binds{};
void vkCmdBindPipeline(int cmd, int point, VkPipeline pipeline) {
    assert(cmd > 0 && cmd < 3 && point >= 0 && point < 2 && pipeline);
    bound[cmd][point] = pipeline;
    ++binds[cmd][point];
}
struct Executor {
@STATE@
    int cmd_ = 1;
    VkPipeline astc_pipeline_ = 201, unswizzle_pipeline_ = 202, bc_pipeline_ = 203;
    bool prof_timing_ = true;
    struct { uint64_t pipe_binds{}; } fine_;
    void begin(int cmd) {
        cmd_ = cmd;
@RESET@
    }
    void dispatch(VkPipeline p) { @DISPATCH@ }
    void astc() { @ASTC@ }
    void unswizzle() { @UNSWIZZLE@ }
    void bc() { @BC@ }
    void graphics(VkPipeline p) {
@GRAPHICS@
    }
};
int main() {
    Executor executor;
    executor.begin(1);
    executor.dispatch(101);
    assert(binds[1][1] == 1 && bound[1][1] == 101);
    executor.dispatch(101);
    assert(binds[1][1] == 1);
    executor.dispatch(102);
    assert(binds[1][1] == 2 && bound[1][1] == 102);

    executor.graphics(301);
    executor.dispatch(102);
    assert(binds[1][0] == 1 && binds[1][1] == 2);
    executor.dispatch(103);
    executor.graphics(301);
    assert(binds[1][0] == 1 && bound[1][0] == 301 && bound[1][1] == 103);
    // Even the same handle value belongs to independent Vulkan bind points.
    executor.graphics(103);
    executor.dispatch(103);
    assert(binds[1][0] == 2 && binds[1][1] == 3);

    for (auto internal : {&Executor::astc, &Executor::unswizzle, &Executor::bc}) {
        const uint32_t before = binds[1][1];
        (executor.*internal)();
        assert(binds[1][1] == before + 1 && bound[1][1] != 103);
        const VkPipeline internal_pipeline = bound[1][1];
        (executor.*internal)();
        assert(binds[1][1] == before + 1 && bound[1][1] == internal_pipeline);
        executor.dispatch(103);
        assert(binds[1][1] == before + 2 && bound[1][1] == 103);
        assert(binds[1][0] == 2 && bound[1][0] == 103);
    }

    // A reused Vulkan command buffer is empty after begin, even with the same handle.
    const uint32_t before_reset = binds[1][1];
    bound[1] = {};
    executor.begin(1);
    executor.dispatch(103);
    executor.graphics(103);
    assert(binds[1][1] == before_reset + 1 && bound[1][1] == 103);
    assert(binds[1][0] == 3 && bound[1][0] == 103);
    executor.begin(2);
    executor.dispatch(103);
    executor.graphics(103);
    assert(binds[2][1] == 1 && binds[2][0] == 1 && bound[2][1] == 103);
    std::cout << "Production compute pipeline binding checks passed: initial, exact reuse, changed pipeline, ASTC, unswizzle, BC, graphics independence and command-buffer resets.\n";
}
'''
    harness = (harness.replace("@STATE@", production[state_start:state_end])
               .replace("@RESET@", production[reset_start:reset_end])
               .replace("@GRAPHICS@", production[graphics_start:graphics_end]))
    for name, call in calls.items():
        harness = harness.replace(f"@{name}@", call)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-compute-pipeline-bind-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "compute_pipeline_bind_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("compute_pipeline_bind_test.exe" if os.name == "nt" else "compute_pipeline_bind_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
