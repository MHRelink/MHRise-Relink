"""Compile the production handle-table and memo-hash paths with counted reads.

The watcher stub supplies page versions; texture_sync_test.cpp covers real
Android write faults, descriptor pools, and the Vulkan memo. Requires MSVC.
"""
from pathlib import Path
import subprocess
import sys

root = Path(__file__).resolve().parents[2]
out = Path(sys.argv[1]) if len(sys.argv) > 1 else root / "build/test-output/mhrise-bindless-handle-hash-test"
out.mkdir(parents=True, exist_ok=True)
source = (root / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
def function(prefix):
    start = source.index(prefix)
    opening = source.index("{", start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]
method = function("const std::vector<Executor::HandleRun>* Executor::handle_runs(")
shader = function("static uint32_t shader_handle(")
start = source.index("                // the handle words themselves (the game rewrites")
start = source.index("const uint64_t first_end", start)
opening = source.index("{", source.index("if (!fast", start))
depth, end = 1, opening + 1
while depth:
    depth += (source[end] == "{") - (source[end] == "}")
    end += 1
memo_words = source[start:end]
fixture = r"""
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <vector>
struct Resource {
    uint32_t size_shift = 2, handle_and_mask = UINT32_MAX, handle_or = 0, shift_left = 0;
    uint32_t cbuf_offset = 0, count = 64;
};
namespace nnsdk::watch {
    uintptr_t base = 0;
    size_t bytes = 0;
    uint64_t version = 1;
    bool enabled = true;
    bool watchable(uintptr_t address, size_t size) {
        return enabled && address >= base && size && size <= bytes && address - base <= bytes - size;
    }
    void collect(uintptr_t address, size_t size, std::vector<uint64_t>& keys, std::vector<std::pair<size_t, size_t>>* changed) {
        assert(watchable(address, size));
        if (keys != std::vector<uint64_t>{version}) {
            keys.assign(1, version);
            if (changed) changed->push_back({0, size});
        }
    }
}
size_t reads = 0;
void* counted_memcpy(void* destination, const void* source, size_t bytes) {
    ++reads;
    return std::memcpy(destination, source, bytes);
}
struct Assigned { bool assigned() const { return false; } };
struct PoolEntry { Assigned texture; };
class Executor {
public:
    struct HandleRun { uint32_t first, word; };
    struct HandleTable {
        uintptr_t address = 0;
        uint32_t count = 0, shift = 0, mask = 0, fixed = 0, left = 0;
        uint64_t pool_epoch = 0, words_hash = 0;
        std::vector<uint64_t> pages;
        std::vector<HandleRun> runs;
    };
    std::array<HandleTable, 32> handle_tables_;
    std::shared_ptr<const std::vector<PoolEntry>> handle_textures_;
    std::shared_ptr<const std::vector<Assigned>> handle_samplers_;
    uint64_t handle_pool_epoch_ = 0;
    std::vector<std::pair<size_t, size_t>> handle_changes_;
    bool bindless_ = true;
    const std::vector<HandleRun>* handle_runs(uintptr_t, uint32_t, const Resource&, uint64_t* = nullptr);
    uint64_t memo_words(uintptr_t address, uint64_t size, const Resource& r);
};
#define memcpy counted_memcpy
""" + shader + "\n" + method + r"""
uint64_t Executor::memo_words(uintptr_t address, uint64_t size, const Resource& r) {
    struct { uintptr_t address; uint64_t size; } u{address, size};
    const bool fast = false;
    uint64_t h = 0x9E3779B97F4A7C15ull;
    auto mix = [&h](uint64_t v) { h = (h ^ v) * 0x100000001B3ull + (h >> 29); };
""" + memo_words + r"""
    return h;
}
#undef memcpy
int main() {
    std::vector<uint32_t> data(32768), fallback(data.size());
    for (size_t i = 0; i < data.size(); ++i) data[i] = static_cast<uint32_t>(i * 17 + 1);
    fallback = data;
    auto address = reinterpret_cast<uintptr_t>(data.data());
    auto unwatchable = reinterpret_cast<uintptr_t>(fallback.data());
    nnsdk::watch::base = address;
    nnsdk::watch::bytes = data.size() * sizeof(uint32_t);
    Executor executor;
    Resource resource;
    const auto first = executor.memo_words(address, 256, resource);
    assert(reads == 64);
    reads = 0;
    assert(executor.memo_words(address, 256, resource) == first && reads == 0);
    data[10] = fallback[10] ^= 4;
    ++nnsdk::watch::version;
    reads = 0;
    const auto dirty = executor.memo_words(address, 256, resource);
    assert(dirty != first && reads == 64);
    reads = 0;
    assert(executor.memo_words(unwatchable, 256, resource) == dirty && reads == 64);
    for (uint32_t count : {0u, 1u, 31u, 32u, 64u}) {
        resource.count = count;
        for (uint32_t shift : {0u, 2u, 16u, 63u, 64u, 255u}) {
            resource.size_shift = shift;
            for (uint32_t offset : {0u, 4u, 252u, 256u}) {
                resource.cbuf_offset = offset;
                assert(executor.memo_words(address, 256, resource) == executor.memo_words(unwatchable, 256, resource));
            }
        }
    }
    resource = {};
    resource.count = 4096;
    resource.size_shift = 5;
    reads = 0;
    assert(executor.memo_words(address, data.size() * 4, resource) == executor.memo_words(unwatchable, data.size() * 4, resource));
    assert(reads == 8192);
    resource = {};
    executor.memo_words(address, 256, resource);
    reads = 0;
    executor.memo_words(address, 256, resource);
    assert(reads == 0);
    for (uint32_t* interpretation : {&resource.handle_and_mask, &resource.handle_or, &resource.shift_left}) {
        *interpretation ^= 1;
        reads = 0;
        executor.memo_words(address, 256, resource);
        assert(reads == 64);
    }
    ++executor.handle_pool_epoch_;
    reads = 0;
    executor.memo_words(address, 256, resource);
    assert(reads == 64);
    nnsdk::watch::enabled = false;
    reads = 0;
    executor.memo_words(address, 256, resource);
    assert(reads == 64);
    std::puts("PASS: stable 64-word memo check reads 0 words (was 64); simulated page-version changes re-read all 64; fallback, count, shift, offset, interpretation, pool epoch, and disabled watcher parity checked");
}
"""
cpp = out / "handle_hash_host_check.cpp"
cpp.write_text(fixture, encoding="utf-8")
compiled = subprocess.run(["cl.exe", "/nologo", "/utf-8", "/std:c++20", "/EHsc", "/O2", str(cpp), f"/Fo{out}/", f"/Fe{out}/handle_hash_host_check.exe"], cwd=out)
compiled.check_returncode()
subprocess.run([str(out / "handle_hash_host_check.exe")], cwd=out, check=True)

