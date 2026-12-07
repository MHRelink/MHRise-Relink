"""Execute production mixed vertex/general reads and snapshot reuse with a small C++ host."""
from pathlib import Path
import os
import re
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
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    begin = function(production, "void Executor::begin()")
    assert begin.index("gather_snapshots_.clear();") < begin.index("f.staging.reset();")
    methods = "\n".join(function(production, signature) for signature in (
        "bool Executor::gather_snapshot_current(", "void Executor::gather_emit(", "bool Executor::gather_overlays(",
        "void Executor::emit_vertex_gathers(", "bool Executor::read_vertex_stream("))
    constants = "\n".join(re.search(pattern, production).group() for pattern in (
        r"constexpr VkDeviceSize kStagingChunk\s*=[^;]+;",
        r"static constexpr uint32_t kGatherMaxPerFrame\s*=[^;]+;",
        r"static constexpr uint64_t kGatherMaxBytesPerFrame\s*=[^;]+;",
        r"static constexpr uint64_t kMirrorMin\s*=[^;]+;"))
    harness = r'''
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <map>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

using VkDeviceSize = uint64_t;
struct Buffer { std::vector<uint8_t> bytes; };
using VkBuffer = Buffer*;
constexpr VkBuffer VK_NULL_HANDLE = nullptr;
struct VkBufferCopy { uint64_t srcOffset, dstOffset, size; };
struct BufferRange { uint64_t address, size; };
struct Staging { struct Alloc { VkBuffer buffer{}; uint64_t offset{}; uint8_t* data{}; }; };
@CONSTANTS@
std::string events;
unsigned cpu_copies{};
void* tracked_memcpy(void* to, const void* from, size_t size) {
    ++cpu_copies;
    return std::memcpy(to, from, size);
}
void require(bool ok, const char* message) { if (!ok) throw std::runtime_error(message); }
void vkCmdCopyBuffer(int, VkBuffer from, VkBuffer to, unsigned count, const VkBufferCopy* regions) {
    for (unsigned i = 0; i < count; ++i) {
        const auto& r = regions[i];
        require(r.srcOffset + r.size <= from->bytes.size(), "GPU source bounds");
        require(r.dstOffset + r.size <= to->bytes.size(), "GPU destination bounds");
        std::memmove(to->bytes.data() + r.dstOffset, from->bytes.data() + r.srcOffset, r.size);
        events += 'C';
    }
}
namespace nnsdk::watch {
bool enabled = true;
uint64_t revision = 1;
bool watchable(uint64_t, uint64_t) { return enabled; }
void collect(uint64_t, uint64_t size, std::vector<uint64_t>& pages,
             std::vector<std::pair<size_t, size_t>>* changed) {
    if (changed && (pages.size() != 1 || pages[0] != revision)) changed->push_back({0, size});
    pages = {revision};
}
}

struct Executor {
    struct Overlay { VkBuffer buffer{}; uint64_t offset{}; } full, merged;
    struct Mirror { VkBuffer buffer{}; } mirror_value;
    struct Cache {
        struct Entry { VkBuffer buffer{}; uint64_t offset{}; } value;
        unsigned calls{};
        const Entry* get(uint64_t, uint64_t, int, uint64_t) { ++calls; return value.buffer ? &value : nullptr; }
    } buffer_cache_;
    struct GatherPart { VkBuffer buffer; uint64_t offset, address, size, revision; };
    struct GatherJob {
        uint64_t address{}, size{};
        std::vector<GatherPart> parts;
        Staging::Alloc al{};
        std::vector<uint64_t> pages;
        bool keep{};
    };
    struct GatherSnapshot {
        Staging::Alloc al{};
        std::vector<uint64_t> pages;
        std::vector<std::pair<uint64_t, uint64_t>> parts;
    };
    std::map<std::pair<uint64_t, uint64_t>, GatherSnapshot> gather_snapshots_;
    std::vector<GatherPart> source_parts;
    std::vector<std::unique_ptr<Buffer>> allocations;
    std::mutex wb_mutex_;
    bool gather_vertex_streams_ = true, allocation_failed = false;
    uint64_t frame_ = 7, gather_frame_ = 7, gather_frame_bytes_ = 0, submit_index_ = 11;
    uint32_t gather_frame_count_ = 0;
    uint64_t prof_gather_{}, prof_gather_streams_{}, prof_gather_bytes_{}, prof_gather_capped_{}, prof_gather_reused_{};
    unsigned collect_calls{}, mirror_calls{}, allocation_calls{}, read_calls{};
    int cmd_{};
    const char* split_why_{};
    VkBuffer buffer(uint64_t size, uint8_t fill) {
        allocations.push_back(std::make_unique<Buffer>(Buffer{std::vector<uint8_t>(size, fill)}));
        return allocations.back().get();
    }
    void note_read(int, uint64_t, uint64_t) { ++read_calls; }
    void note_gpu_work() {}
    void barrier() { events += 'B'; }
    const Overlay* find_overlay(uint64_t, uint64_t, uint64_t* offset) {
        if (!full.buffer) return nullptr;
        *offset = full.offset;
        return &full;
    }
    const Overlay* merge_overlays(uint64_t, uint64_t, uint64_t* offset, bool) {
        if (!merged.buffer) return nullptr;
        *offset = merged.offset;
        return &merged;
    }
    bool gather_collect(uint64_t address, uint64_t size, std::vector<GatherPart>& parts) {
        ++collect_calls;
        for (const auto& p : source_parts)
            if (p.address < address + size && address < p.address + p.size) parts.push_back(p);
        return !parts.empty();
    }
    const Mirror* mirror(uint64_t, uint64_t, uint64_t* offset) {
        ++mirror_calls;
        *offset = 5;
        return mirror_value.buffer ? &mirror_value : nullptr;
    }
    Staging::Alloc alloc_read_snapshot(uint64_t, uint64_t size) {
        ++allocation_calls;
        if (allocation_failed) return {};
        auto b = buffer(size + 13, 0xee);
        return {b, 13, b->bytes.data() + 13};
    }
    bool gather_snapshot_current(GatherSnapshot&, const GatherJob&);
    void gather_emit(const GatherJob&);
    bool gather_overlays(uint64_t, uint64_t, VkBuffer*, uint64_t*, const uint8_t** = nullptr);
    void emit_vertex_gathers(std::vector<GatherJob>&);
    bool read_vertex_stream(BufferRange, bool, VkBuffer&, uint64_t&, bool&, std::vector<GatherJob>&);
};
#define memcpy tracked_memcpy
@METHODS@
#undef memcpy

struct Fixture {
    Executor e;
    std::vector<uint8_t> guest;
    BufferRange range;
    explicit Fixture(uint64_t size = 96) : guest(size + 16, 0x11), range{uint64_t(guest.data() + 8), size} {
        nnsdk::watch::enabled = true;
        nnsdk::watch::revision = 1;
        events.clear();
        cpu_copies = 0;
        e.buffer_cache_.value = {e.buffer(size + 3, 0x11), 3};
    }
    void mixed() {
        e.source_parts = {
            {e.buffer(31, 0xa1), 7, range.address - 8, 24, 10},
            {e.buffer(19, 0xb2), 3, range.address + range.size / 2, 16, 20},
            {e.buffer(21, 0xc3), 5, range.address + range.size - 8, 16, 30},
        };
    }
    struct Read {
        bool ok{}, gpu{};
        VkBuffer buffer{};
        uint64_t offset{};
        const uint8_t* host{};
        std::vector<Executor::GatherJob> jobs;
    };
    Read read(bool mirror = true) {
        Read out;
        out.ok = e.read_vertex_stream(range, mirror, out.buffer, out.offset, out.gpu, out.jobs);
        return out;
    }
    Read read_general() {
        Read out;
        out.ok = e.gather_overlays(range.address, range.size, &out.buffer, &out.offset, &out.host);
        return out;
    }
    void verify(Read& out) {
        require(out.ok && out.gpu && out.jobs.size() == 1, "mixed stream fell back to stale CPU data");
        require(e.buffer_cache_.calls == 0 && e.mirror_calls == 0, "mixed stream consulted a CPU-only cache");
        require(out.buffer->bytes[out.offset] == 0x11, "GPU copy must remain deferred until the batch");
        e.emit_vertex_gathers(out.jobs);
        require(events == "BCCCB", "mixed copies need both batch barriers");
        verify_bytes(out);
    }
    void verify_bytes(const Read& out) {
        for (uint64_t i = 0; i < range.size; ++i) {
            const uint8_t want = i < 16 ? 0xa1 : i >= range.size - 8 ? 0xc3 :
                i >= range.size / 2 && i < range.size / 2 + 16 ? 0xb2 : guest[i + 8];
            require(out.buffer->bytes[out.offset + i] == want, "GPU parts or CPU gaps were copied incorrectly");
        }
        require(out.buffer->bytes[out.offset - 1] == 0xee, "snapshot prefix overwritten");
    }
};

void mixed_budget(uint64_t size, uint32_t count, uint64_t bytes) {
    Fixture f(size);
    f.mixed();
    f.e.gather_frame_count_ = count;
    f.e.gather_frame_bytes_ = bytes;
    if (size >= kMirrorMin) f.e.mirror_value.buffer = f.e.buffer(size + 5, 0x11);
    auto out = f.read();
    f.verify(out);
}
void overlay(bool merge) {
    Fixture f;
    f.mixed();
    auto& source = merge ? f.e.merged : f.e.full;
    source = {f.e.buffer(f.range.size + 9, 0x5a), 9};
    auto out = f.read();
    require(out.ok && out.gpu && out.buffer == source.buffer && out.offset == 9 && out.jobs.empty(),
            "complete overlay/merge fast path changed");
    require(f.e.allocation_calls == 0 && f.e.buffer_cache_.calls == 0 && f.e.mirror_calls == 0,
            "complete overlay unnecessarily copied or used CPU cache");
}
void snapshot(unsigned invalidation) {
    Fixture f;
    f.mixed();
    auto first = f.read();
    f.verify(first);
    events.clear();
    if (invalidation == 1) {
        ++f.e.source_parts[0].revision;
    } else if (invalidation == 2) {
        ++nnsdk::watch::revision;
        f.guest[8 + 24] = 0x66;
    } else if (invalidation == 3) {
        nnsdk::watch::enabled = false;
    }
    auto next = f.read();
    if (!invalidation) {
        require(next.ok && next.gpu && next.buffer == first.buffer && next.offset == first.offset && next.jobs.empty(),
                "valid mixed snapshot was not reused");
        require(f.e.allocation_calls == 1 && f.e.prof_gather_reused_ == 1 && events.empty(),
                "valid snapshot created extra work");
    } else {
        require(next.buffer != first.buffer && f.e.allocation_calls == 2 && !f.e.prof_gather_reused_,
                "invalid mixed snapshot was reused");
        f.verify(next);
        require(nnsdk::watch::enabled || f.e.gather_snapshots_.empty(), "unwatchable snapshot was cached");
    }
}
void cpu(unsigned path) {
    Fixture f(path == 1 ? kMirrorMin : 96);
    if (path == 1) f.e.mirror_value.buffer = f.e.buffer(f.range.size + 5, 0x11);
    if (path >= 2) f.e.buffer_cache_.value.buffer = nullptr;
    f.e.allocation_failed = path == 3;
    auto out = f.read();
    if (path == 3) {
        require(!out.ok && !out.buffer && out.jobs.empty(), "failed CPU allocation reported success");
        return;
    }
    require(out.ok && !out.gpu && out.jobs.empty(), "CPU-only stream entered GPU gather path");
    if (path == 0) require(out.buffer == f.e.buffer_cache_.value.buffer && out.offset == 3, "CPU cache path changed");
    if (path == 1) require(out.buffer == f.e.mirror_value.buffer && out.offset == 5 && !f.e.buffer_cache_.calls,
                           "CPU mirror path changed");
    if (path == 2) require(out.offset == 13 && std::memcmp(out.buffer->bytes.data() + out.offset,
                           f.guest.data() + 8, f.range.size) == 0, "CPU fallback snapshot changed");
}
void allocation_failure() {
    Fixture f;
    f.mixed();
    f.e.gather_frame_count_ = kGatherMaxPerFrame;
    f.e.allocation_failed = true;
    auto out = f.read();
    require(!out.ok && !out.buffer && out.jobs.empty() && !f.e.buffer_cache_.calls && !f.e.mirror_calls,
            "failed mixed allocation returned stale CPU data");
}
void general_snapshot(unsigned invalidation) {
    Fixture f;
    f.mixed();
    if (invalidation == 7) nnsdk::watch::enabled = false;
    auto first = f.read_general();
    require(first.ok && first.host == first.buffer->bytes.data() + first.offset, "general snapshot host view changed");
    require(events == "BCCCB" && cpu_copies == 1, "first general snapshot omitted its copies/barriers");
    f.verify_bytes(first);
    const auto original = first.buffer->bytes;
    events.clear();
    if (invalidation == 1) {
        ++f.e.source_parts[0].revision;
        f.e.source_parts[0].buffer->bytes[15] = 0x77;
    } else if (invalidation == 2) {
        ++nnsdk::watch::revision;
        f.guest[8 + 24] = 0x66;
    } else if (invalidation == 3) {
        f.e.source_parts.erase(f.e.source_parts.begin() + 1);
    } else if (invalidation == 4) {
        ++f.range.address;
        --f.range.size;
    } else if (invalidation == 5) {
        --f.range.size;
    } else if (invalidation == 6) {
        f.e.gather_snapshots_.clear(); // Executor::begin clears before resetting its staging.
    } else if (invalidation == 8) {
        nnsdk::watch::enabled = false;
    }
    auto next = f.read_general();
    require(next.ok && next.host == next.buffer->bytes.data() + next.offset, "general snapshot host pointer lost");
    if (!invalidation) {
        require(next.buffer == first.buffer && next.offset == first.offset && next.host == first.host,
                "unchanged general snapshot was not reused");
        require(f.e.allocation_calls == 1 && cpu_copies == 1 && events.empty(),
                "unchanged general snapshot copied CPU/GPU data or emitted barriers");
    } else {
        const size_t copies = invalidation == 3 ? 2 : 3;
        require(next.buffer != first.buffer && f.e.allocation_calls == 2 && cpu_copies == 2 &&
                events == std::string("B") + std::string(copies, 'C') + 'B',
                "changed general snapshot did not rebuild its CPU/GPU data and barriers");
        require(first.buffer->bytes == original, "new general snapshot changed an earlier draw's immutable bytes");
        if (invalidation == 1) require(next.host[0] == 0x77, "new GPU revision was not copied");
        if (invalidation == 2) require(next.host[24] == 0x66, "CPU page update was not copied");
        if (invalidation == 3) require(next.host[f.range.size / 2] == 0x11, "removed overlay survived in cached data");
        if (invalidation == 7 || invalidation == 8)
            require(f.e.gather_snapshots_.empty(), "unwatchable general snapshot was cached");
    }
}
void general_cpu_and_failure() {
    Fixture f;
    auto cpu = f.read_general();
    require(cpu.ok && !cpu.buffer && !cpu.host && !f.e.allocation_calls && !cpu_copies && events.empty(),
            "CPU-only general read allocated or recorded GPU commands");
    f.mixed();
    f.e.allocation_failed = true;
    auto failure = f.read_general();
    require(!failure.ok && !failure.buffer && !failure.host && !cpu_copies && events.empty() && f.e.gather_snapshots_.empty(),
            "failed general allocation cached or recorded incomplete data");
    f.e.allocation_failed = false;
    auto valid = f.read_general();
    require(valid.ok && valid.buffer && cpu_copies == 1, "failed general allocation prevented a retry");
    events.clear();
    ++nnsdk::watch::revision;
    f.e.allocation_failed = true;
    failure = f.read_general();
    require(!failure.ok && !failure.buffer && !failure.host && cpu_copies == 1 && events.empty() && f.e.gather_snapshots_.empty(),
            "invalidated general snapshot was reused after allocation failure");
}
void shared_snapshot(bool vertex_first) {
    Fixture f;
    f.mixed();
    auto first = vertex_first ? f.read() : f.read_general();
    if (vertex_first) f.verify(first);
    else f.verify_bytes(first);
    events.clear();
    auto next = vertex_first ? f.read_general() : f.read();
    require(next.ok && next.buffer == first.buffer && next.offset == first.offset && next.jobs.empty(),
            "vertex/general paths did not share their valid immutable snapshot");
    require(!vertex_first || next.host == first.buffer->bytes.data() + first.offset,
            "general reuse of a vertex snapshot lost its host pointer");
    require(f.e.allocation_calls == 1 && cpu_copies == 1 && events.empty(),
            "vertex/general snapshot reuse emitted extra CPU/GPU copies or barriers");
}
int main() {
    unsigned failed = 0, total = 0;
    auto test = [&](const char* name, auto run) {
        ++total;
        try { run(); std::cout << "PASS " << name << '\n'; }
        catch (const std::exception& e) { ++failed; std::cerr << "FAIL " << name << ": " << e.what() << '\n'; }
    };
    test("16 gathers exhausted", [] { mixed_budget(96, kGatherMaxPerFrame, 0); });
    test("24 MiB exhausted", [] { mixed_budget(96, 0, kGatherMaxBytesPerFrame); });
    test("window above 4 MiB", [] { mixed_budget(kGatherWindowMax + 16, 0, 0); });
    test("stale mirror after cap", [] { mixed_budget(kMirrorMin, kGatherMaxPerFrame, 0); });
    test("exact remaining budget", [] { mixed_budget(kGatherWindowMax, kGatherMaxPerFrame - 1,
                                                      kGatherMaxBytesPerFrame - kGatherWindowMax); });
    test("complete overlay", [] { overlay(false); });
    test("persistent overlay merge", [] { overlay(true); });
    test("valid snapshot", [] { snapshot(0); });
    test("overlay revision changed", [] { snapshot(1); });
    test("CPU pages changed", [] { snapshot(2); });
    test("watching unavailable", [] { snapshot(3); });
    test("CPU cache", [] { cpu(0); });
    test("CPU mirror", [] { cpu(1); });
    test("CPU staging fallback", [] { cpu(2); });
    test("CPU allocation failure", [] { cpu(3); });
    test("mixed allocation failure", allocation_failure);
    test("general unchanged snapshot", [] { general_snapshot(0); });
    test("general GPU revision changed", [] { general_snapshot(1); });
    test("general CPU pages changed", [] { general_snapshot(2); });
    test("general overlay list changed", [] { general_snapshot(3); });
    test("general address changed", [] { general_snapshot(4); });
    test("general size changed", [] { general_snapshot(5); });
    test("general new command buffer", [] { general_snapshot(6); });
    test("general unwatchable fallback", [] { general_snapshot(7); });
    test("general watching unavailable", [] { general_snapshot(8); });
    test("general CPU-only and allocation failure", general_cpu_and_failure);
    test("vertex to general snapshot reuse", [] { shared_snapshot(true); });
    test("general to vertex snapshot reuse", [] { shared_snapshot(false); });
    std::cout << total - failed << '/' << total << " production mixed vertex/general snapshot checks passed.\n";
    return failed ? 1 : 0;
}
'''
    harness = harness.replace("@CONSTANTS@", constants).replace("@METHODS@", methods)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-mixed-vertex-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "mixed_vertex_stream_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("mixed_vertex_stream_test.exe" if os.name == "nt" else "mixed_vertex_stream_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
