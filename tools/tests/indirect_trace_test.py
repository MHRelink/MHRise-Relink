"""Exercise production GPU indirect snapshots with an ordered fake command queue."""
from pathlib import Path
import json
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def function(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth, end = 1, brace + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


def main():
    executor = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    state_start = executor.index("    struct TracedIndirectDraw {")
    state_end = executor.index("    // DEPURACIÓN: con <datos>/profundidad_lequal", state_start)
    draw_start = executor.index("void Executor::draw(const cmd::Draw& in)")
    hook_start = executor.index("    const size_t indirect_trace_index =", draw_start)
    hook_end = executor.index("    prof_split(", hook_start)
    render = executor.index("    if (!ensure_render_pass(", hook_end)
    recorded_start = executor.index("    if (indirect_trace_index <", render)
    recorded_end = executor.index("    if (writes_storage)", recorded_start)
    assert hook_start < hook_end < render < recorded_start
    assert "frame_ == trace_frame_ && full_trace_ && gpu_args" in executor[hook_start:hook_end]
    frame_start = executor.index("void Executor::dump_frame(")
    assert executor.index("finish(true);", frame_start) < executor.index("dump_indirect_trace();", frame_start)
    finish = function(executor, "void Executor::finish(bool wait)")
    assert finish.index("vkQueueSubmit(") < finish.index("traced_indirect_submit_failed_ = true")
    failure_hook = function(finish, "    if (r != VK_SUCCESS)")

    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-indirect-trace-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    harness = r'''
#include <algorithm>
#include <cassert>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <iostream>
#include <map>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>
#include @RESOURCE_REF@

using VkBuffer = uint64_t;
using VkDeviceSize = uint64_t;
using VkResult = int;
constexpr int VK_SUCCESS = 0;
constexpr uint32_t VK_PIPELINE_STAGE_TRANSFER_BIT = 1, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT = 2;
constexpr uint32_t VK_PIPELINE_STAGE_HOST_BIT = 4, VK_ACCESS_TRANSFER_READ_BIT = 8;
constexpr uint32_t VK_ACCESS_TRANSFER_WRITE_BIT = 16, VK_ACCESS_MEMORY_READ_BIT = 32;
constexpr uint32_t VK_ACCESS_MEMORY_WRITE_BIT = 64, VK_ACCESS_HOST_READ_BIT = 128;
struct Access { uint32_t stage{}, access{}; };
constexpr Access prior_writes{2, 64}, transfer_read{1, 8};
struct VkBufferCopy { VkDeviceSize srcOffset{}, dstOffset{}, size{}; };
struct Copy { VkBuffer source, target; VkBufferCopy region; };
std::map<VkBuffer, std::vector<uint8_t>> buffers;
std::vector<std::function<void()>> pending;
std::vector<Copy> copies;
std::vector<std::string> events, logs;
VkResult wait_result = VK_SUCCESS;
size_t wait_calls{};
VkBuffer next_buffer = 1;

VkBuffer new_buffer(size_t size) {
    const auto id = next_buffer++;
    buffers.emplace(id, std::vector<uint8_t>(size, 0xcd));
    return id;
}
void put(VkBuffer buffer, size_t offset, std::initializer_list<uint32_t> words) {
    assert(offset + words.size() * 4 <= buffers.at(buffer).size());
    memcpy(buffers.at(buffer).data() + offset, words.begin(), words.size() * 4);
}
uint32_t word(const uint8_t* p) { uint32_t value; memcpy(&value, p, 4); return value; }
void gpu_put(VkBuffer buffer, size_t offset, std::initializer_list<uint32_t> words) {
    const std::vector<uint32_t> data(words);
    pending.push_back([=] { memcpy(buffers.at(buffer).data() + offset, data.data(), data.size() * 4); });
}
void execute_pending() {
    for (auto& command : pending) command();
    pending.clear();
}
void vkCmdCopyBuffer(int, VkBuffer source, VkBuffer target, uint32_t count, const VkBufferCopy* regions) {
    for (uint32_t i = 0; i < count; ++i) {
        const auto region = regions[i];
        copies.push_back({source, target, region});
        events.emplace_back("copy");
        pending.push_back([=] {
            const auto& src = buffers.at(source);
            auto& dst = buffers.at(target);
            assert(region.srcOffset + region.size <= src.size());
            assert(region.dstOffset + region.size <= dst.size());
            memcpy(dst.data() + region.dstOffset, src.data() + region.srcOffset, region.size);
        });
    }
}
void sync_memory(int, Access source, Access target) {
    assert(source.stage && target.stage);
    events.emplace_back("barrier");
}
std::mutex& vk_queue_mutex() { static std::mutex mutex; return mutex; }
struct Vulkan { int queue{1}; } vulkan;
Vulkan* vk() { return &vulkan; }
VkResult vkQueueWaitIdle(int) {
    ++wait_calls;
    if (wait_result == VK_SUCCESS) execute_pending();
    return wait_result;
}
const char* vk_result_name(VkResult) { return "test queue failure"; }
void capture_log(const char* format, ...) {
    char text[1024];
    va_list args;
    va_start(args, format);
    vsnprintf(text, sizeof text, format, args);
    va_end(args);
    logs.emplace_back(text);
}
#define NVN_LOG(...) capture_log(__VA_ARGS__)
int mkdir(const char*, int) { return 0; }

struct Staging {
    struct Alloc { VkBuffer buffer{}; VkDeviceSize offset{}; uint8_t* data{}; };
    VkBuffer buffer{};
    size_t used_bytes{}, alloc_calls{}, reset_calls{}, trim_calls{};
    bool fail{};
    Staging(size_t, bool) {}
    size_t used() const { return used_bytes; }
    Alloc alloc(size_t size, size_t alignment) {
        ++alloc_calls;
        if (fail) return {};
        if (!buffer) buffer = new_buffer((2u << 20) + 64);
        const size_t offset = (used_bytes + alignment - 1) / alignment * alignment;
        assert(offset + size <= (2u << 20));
        used_bytes = offset + size;
        return {buffer, 64 + offset, buffers.at(buffer).data() + 64 + offset};
    }
    void reset() { ++reset_calls; used_bytes = 0; fail = false; }
    void trim(size_t keep) {
        ++trim_calls;
        if (!keep && buffer) { buffers.erase(buffer); buffer = 0; }
    }
};
namespace cmd {
struct Draw {
    uint64_t indirect{1}, draw_count{3}, index_address{5};  // deliberately unreadable guest addresses
    int index_type{1}, max_draws{3}, stride{28};
};
}
enum class Stage { Vertex, Fragment };
struct Program { uint64_t print{}; } vertex{0x123}, fragment{0x456};
struct Texture { struct Desc { int width{640}, height{360}; } desc; } target;
struct State {
    Program* stages[2]{&vertex, &fragment};
    struct Targets {
        nvn::ResourceRef<Texture> depth{&target};
        int count{1};
        nvn::ResourceRef<Texture> colors[1]{&target};
    } rt;
    struct DepthStencil { bool depth_write{true}; } depth_stencil;
};
struct Executor {
@STATE@
    uint64_t frame_{41}, trace_frame_{41}, traced_draws_{9};
    bool full_trace_{true}, targets_changed_{};
    int cmd_{};
    const char* split_why_{};
    State st_;
    size_t wait_all_calls{};
    void end_render_pass() { events.emplace_back("end_pass"); }
    void begin() { events.emplace_back("begin"); }
    void note_gpu_work() { events.emplace_back("work"); }
    void wait_all() { ++wait_all_calls; }
    void crumb_report() {}
    void submit_result(VkResult r) {
@SUBMIT_FAILURE@
    }
    void capture(const cmd::Draw& in, VkBuffer gpu_args, VkDeviceSize gpu_args_offset,
                 VkBuffer count_buf = 0, VkDeviceSize count_offset = 0, uint32_t multi_draws = 1,
                 VkBuffer check_buf = 0, VkDeviceSize check_offset = 0, bool record_draw = true) {
        const bool multi = in.draw_count != 0;
        const uint64_t index_bytes = 1024;
@HOOK@
        if (record_draw) {
@RECORDED@
        }
    }
};
@TRACE@
@DUMP@

std::string output_file(uint64_t frame) {
    return std::string(@OUTPUT@) + "/f" + std::to_string(frame) + "_indirect.txt";
}
std::string read_output(uint64_t frame) {
    std::ifstream file(output_file(frame));
    assert(file.good());
    std::ostringstream contents;
    contents << file.rdbuf();
    return contents.str();
}
bool contains(const std::string& text, const std::string& part) { return text.find(part) != std::string::npos; }
bool logged(const std::string& part) {
    return std::any_of(logs.begin(), logs.end(), [&](const auto& line) { return contains(line, part); });
}
void observations() {
    assert(pending.empty());
    copies.clear(); events.clear(); logs.clear(); wait_calls = 0; wait_result = VK_SUCCESS;
}

int main() {
    cmd::Draw draw;
    Staging slot(4096, true);
    const auto overlay = slot.alloc(512, 4);
    const auto args_offset = overlay.offset + 40;
    const auto count_buffer = new_buffer(64);
    constexpr size_t count_offset = 12;
    for (size_t k = 0; k < 3; ++k)
        put(overlay.buffer, args_offset + k * 28, {1, 2, 4, uint32_t(-9), 12});
    put(count_buffer, count_offset, {0});
    Executor ordered;
    gpu_put(overlay.buffer, args_offset, {7});
    gpu_put(count_buffer, count_offset, {5});
    ordered.capture(draw, overlay.buffer, args_offset, count_buffer, count_offset);
    gpu_put(overlay.buffer, args_offset, {17});
    gpu_put(count_buffer, count_offset, {1});
    ordered.capture(draw, overlay.buffer, args_offset, count_buffer, count_offset);
    gpu_put(overlay.buffer, args_offset, {77});
    gpu_put(count_buffer, count_offset, {0});
    assert(copies.size() == 4 && ordered.traced_indirect_draws_.size() == 2);
    const auto first = ordered.traced_indirect_draws_[0];
    const auto second = ordered.traced_indirect_draws_[1];
    assert(first.snapshot != second.snapshot && word(first.snapshot) == 0xcdcdcdcd);
    assert(copies[0].source == overlay.buffer && copies[0].region.srcOffset == args_offset);
    assert(copies[1].source == count_buffer && copies[1].region.srcOffset == count_offset);
    assert(copies[0].target != overlay.buffer && copies[0].region.dstOffset != 0);
    assert(copies[0].region.size == 76 && copies[1].region.dstOffset == copies[0].region.dstOffset + 76);
    const std::vector<std::string> one{"end_pass", "begin", "work", "barrier", "copy", "copy", "barrier"};
    assert(std::equal(one.begin(), one.end(), events.begin()) && ordered.targets_changed_);
    execute_pending();
    assert(word(first.snapshot) == 7 && word(first.snapshot + first.args_bytes) == 5);
    assert(word(second.snapshot) == 17 && word(second.snapshot + second.args_bytes) == 1);
    slot.reset(); slot.trim(0);  // free/reassign the old slot and overlay after its GPU work completes
    const auto replacement = slot.alloc(512, 4);
    put(replacement.buffer, replacement.offset + 40, {999});
    assert(word(first.snapshot) == 7 && word(second.snapshot) == 17);
    ordered.dump_indirect_trace();
    const auto text = read_output(41);
    assert(contains(text, "target 640x360 colors 1 depth_write 1"));
    assert(contains(text, "count_mode 1 raw_count 5 max 3 stride 28"));
    assert(contains(text, "arg 0 active 1: 7 2 4 -9 12"));
    assert(contains(text, "arg 2 active 1: 1 2 4 -9 12"));
    assert(contains(text, "arg 1 active 0: 1 2 4 -9 12"));
    assert(contains(text, "arg 0 active 1: 17 2 4 -9 12"));
    assert(ordered.traced_indirect_draws_.empty() && !ordered.traced_indirect_arena_.used());
    assert(ordered.traced_indirect_frame_ == UINT64_MAX && ordered.wait_all_calls == 1);

    observations();
    const auto source = new_buffer(1024);
    for (size_t k = 0; k < 3; ++k) put(source, 32 + k * 28, {10, 2, 3, uint32_t(-2), 9});
    Executor cpu;
    cpu.frame_ = cpu.trace_frame_ = 42;
    cpu.capture(draw, source, 32, 0, 0, 2);
    assert(copies.size() == 1 && cpu.traced_indirect_draws_[0].count_mode == 0);
    cpu.dump_indirect_trace();
    assert(contains(read_output(42), "count_mode 0 raw_count 2 max 3"));
    assert(contains(read_output(42), "arg 2 active 0:"));

    observations();
    cmd::Draw nonindexed;
    nonindexed.index_type = -1; nonindexed.draw_count = 0;
    put(source, 44, {31, 2, 7, 11});
    put(count_buffer, count_offset, {0});
    Executor checked;
    checked.frame_ = checked.trace_frame_ = 43;
    checked.capture(nonindexed, source, 44, 0, 0, 1, count_buffer, count_offset);
    assert(copies[0].region.size == 16 && checked.traced_indirect_draws_[0].count_mode == 2);
    checked.dump_indirect_trace();
    assert(contains(read_output(43), "count_mode 2 raw_count 0 max 1 stride 16 indexed 0"));
    assert(contains(read_output(43), "arg 0 active 0: 31 2 7 0 11"));

    observations();
    Executor unrecorded;
    unrecorded.frame_ = unrecorded.trace_frame_ = 44;
    unrecorded.capture(draw, source, 32, 0, 0, 3, 0, 0, false);
    unrecorded.dump_indirect_trace();
    assert(contains(read_output(44), "recorded 0") && !contains(read_output(44), "active 1:"));

    observations();
    Executor gated;
    gated.full_trace_ = false; gated.capture(draw, source, 32);
    gated.full_trace_ = true; gated.frame_++; gated.capture(draw, source, 32);
    gated.frame_--; gated.capture(draw, 0, 32);
    assert(copies.empty() && gated.traced_indirect_draws_.empty() && !gated.traced_indirect_skipped_);

    Executor invalid;
    auto reject = [&](const cmd::Draw& bad) {
        const auto before_copies = copies.size(), before_records = invalid.traced_indirect_draws_.size();
        const auto before_bytes = invalid.traced_indirect_arena_.used();
        const auto omitted = invalid.traced_indirect_skipped_;
        invalid.trace_indirect_draw(bad, source, 32, count_buffer, count_offset, 1, false, 128);
        assert(copies.size() == before_copies && invalid.traced_indirect_draws_.size() == before_records);
        assert(invalid.traced_indirect_arena_.used() == before_bytes && invalid.traced_indirect_skipped_ == omitted + 1);
    };
    for (int max_draws : {0, -1, int(Executor::kIndirectTraceBytes / 20 + 1)}) {
        auto bad = draw; bad.max_draws = max_draws; bad.stride = 20; reject(bad);
    }
    for (int stride : {0, -4, 19, 22}) { auto bad = draw; bad.stride = stride; reject(bad); }
    invalid.traced_indirect_arena_.used_bytes = Executor::kIndirectTraceBytes - 4; reject(draw);
    invalid.traced_indirect_arena_.used_bytes = 0;
    invalid.traced_indirect_draws_.resize(Executor::kIndirectTraceDraws); reject(draw);
    invalid.traced_indirect_draws_.clear();
    invalid.traced_indirect_frame_ = invalid.frame_ - 1; reject(draw);
    invalid.traced_indirect_frame_ = UINT64_MAX;
    invalid.traced_indirect_arena_.fail = true; reject(draw);
    assert(invalid.traced_indirect_arena_.alloc_calls == 1);
    invalid.dump_indirect_trace();
    assert(logged("omitted, none saved") && !wait_calls && !invalid.traced_indirect_skipped_);

    observations();
    Executor retry;
    retry.frame_ = retry.trace_frame_ = 45;
    retry.capture(draw, source, 32, 0, 0, 2);
    const auto saved = retry.traced_indirect_draws_[0].snapshot;
    const auto used = retry.traced_indirect_arena_.used();
    retry.traced_indirect_draws_[0].snapshot = reinterpret_cast<const uint8_t*>(1);
    wait_result = -4;
    retry.dump_indirect_trace();
    assert(retry.traced_indirect_draws_.size() == 1 && retry.traced_indirect_arena_.used() == used);
    assert(!retry.wait_all_calls && !retry.traced_indirect_arena_.reset_calls && !pending.empty());
    assert(!std::ifstream(output_file(45)).good() && logged("unavailable"));
    retry.traced_indirect_draws_[0].snapshot = saved;
    wait_result = VK_SUCCESS;
    retry.dump_indirect_trace();
    assert(contains(read_output(45), "raw_count 2") && retry.traced_indirect_draws_.empty());

    observations();
    Executor failed_submit;
    failed_submit.frame_ = failed_submit.trace_frame_ = 46;
    failed_submit.submit_result(-1);
    assert(!failed_submit.traced_indirect_submit_failed_);
    failed_submit.capture(draw, source, 32);
    failed_submit.submit_result(VK_SUCCESS);
    assert(!failed_submit.traced_indirect_submit_failed_);
    failed_submit.submit_result(-1);
    assert(failed_submit.traced_indirect_submit_failed_);
    failed_submit.traced_indirect_draws_[0].snapshot = reinterpret_cast<const uint8_t*>(1);
    failed_submit.dump_indirect_trace();
    assert(!std::ifstream(output_file(46)).good() && logged("submission failed"));
    assert(failed_submit.traced_indirect_draws_.empty() && !failed_submit.traced_indirect_submit_failed_);
    assert(!failed_submit.traced_indirect_arena_.buffer && failed_submit.wait_all_calls == 1);
    std::cout << "Production indirect GPU snapshot checks passed: bound buffers/offsets, ordered copies, independent arena, all count modes, command layouts, bounds, gating, wait retry and submit failure.\n";
}
'''
    harness = (harness.replace("@STATE@", executor[state_start:state_end])
               .replace("@HOOK@", executor[hook_start:hook_end])
               .replace("@RECORDED@", executor[recorded_start:recorded_end])
               .replace("@SUBMIT_FAILURE@", failure_hook)
               .replace("@TRACE@", function(executor, "void Executor::trace_indirect_draw("))
               .replace("@DUMP@", function(executor, "void Executor::dump_indirect_trace()"))
               .replace('"/storage/emulated/0/NieR-volcados"', json.dumps(run.as_posix()))
               .replace("@RESOURCE_REF@", json.dumps((ROOT / "runtime/src/nnsdk/nvn/resource_ref.h").as_posix()))
               .replace("@OUTPUT@", json.dumps(run.as_posix())))
    source = run / "indirect_trace_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("indirect_trace_test.exe" if os.name == "nt" else "indirect_trace_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", "/D_CRT_SECURE_NO_WARNINGS",
                str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
