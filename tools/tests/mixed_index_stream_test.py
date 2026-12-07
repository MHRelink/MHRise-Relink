"""Run the real draw index-window/overlay routing in a small C++ host."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    executor = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    start = executor.index("    const uint8_t* indices = d.index_type >= 0")
    end = executor.index("    const VkBuffer cached_index_buffer =", start)
    routing = executor[start:end]
    harness = r'''
#include <algorithm>
#include <cassert>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <vector>
using uint8_t = std::uint8_t;
using uint32_t = std::uint32_t;
using uint64_t = std::uint64_t;
using VkBuffer = uint64_t;
using VkDeviceSize = uint64_t;
constexpr VkBuffer VK_NULL_HANDLE = 0;
constexpr size_t kStagingChunk = 16 << 20;
#define NVN_LOG(...) ((void)0)

struct Staging {
    struct Alloc { VkBuffer buffer{}; VkDeviceSize offset{}; uint8_t* data{}; };
    bool fail{};
    size_t bytes{}, calls{};
    std::vector<uint8_t> data;
    Alloc alloc(size_t size, size_t) {
        ++calls;
        bytes = size;
        if (fail || size > kStagingChunk) return {};
        data.resize(size);
        return {40, 16, data.data()};
    }
};
struct BufferCache {
    struct Entry {} entry;
    bool available{};
    size_t calls{}, bytes{};
    const Entry* get(uint64_t address, size_t size, int, uint64_t) {
        ++calls;
        bytes = size;
        return address && size && size <= kStagingChunk && available ? &entry : nullptr;
    }
};
struct Fixture {
    struct Draw { int index_type{1}, count{}, primitive{4}; uint64_t index_address{}; } d;
    struct Overlay { uint64_t address{}, size{}; VkBuffer buffer{10}; VkDeviceSize offset{}; uint8_t fill{0xa5}; };
    struct Mirror { VkBuffer buffer{30}; } mirror_value;
    std::vector<Overlay> overlays;
    std::vector<uint8_t> memory, gathered;
    Staging staging;
    Staging* staging_{&staging};
    BufferCache buffer_cache_;
    bool multi{}, pool_available{true}, window_available{}, mirror_available{}, gather_fail{}, completed{};
    VkBuffer gpu_args{1}, out_gpu{}, out_host{}, out_mirror{};
    VkDeviceSize out_offset{};
    uint64_t frame_{}, trace_frame_{1}, submit_index_{};
    size_t pool_bytes{}, window_bytes{}, probes{}, gathers{}, probe_bytes{}, gather_bytes{}, out_bytes{};
    bool out_cached{};
    int skipped{-1};
    explicit Fixture(size_t size = 256) : memory(size, 0x11), pool_bytes(size), window_bytes(size) {
        d.index_address = reinterpret_cast<uint64_t>(memory.data());
    }
    uint32_t index_size(int type) { return 1u << type; }
    bool pool_range(uint64_t, uint64_t* base, uint64_t* size) {
        *base = reinterpret_cast<uint64_t>(memory.data());
        *size = pool_bytes;
        return pool_available;
    }
    bool index_window(uint64_t, uint64_t* base, uint64_t* size) {
        *base = reinterpret_cast<uint64_t>(memory.data());
        *size = window_bytes;
        return window_available;
    }
    const Mirror* mirror(uint64_t, uint64_t, VkDeviceSize* offset, bool) {
        *offset = 0;
        return mirror_available ? &mirror_value : nullptr;
    }
    const Overlay* find_overlay(uint64_t address, uint64_t bytes, VkDeviceSize* offset) {
        ++probes;
        probe_bytes = bytes;
        for (const auto& overlay : overlays) {
            if (bytes && address >= overlay.address && address + bytes <= overlay.address + overlay.size) {
                *offset = overlay.offset + address - overlay.address;
                return &overlay;
            }
        }
        return nullptr;
    }
    bool gather_overlays(uint64_t address, uint64_t bytes, VkBuffer* buffer, VkDeviceSize* offset) {
        ++gathers;
        gather_bytes = bytes;
        *buffer = 0;
        bool overlap = false;
        for (const auto& overlay : overlays)
            overlap |= bytes && overlay.address < address + bytes && address < overlay.address + overlay.size;
        if (!overlap) return true;
        if (gather_fail) return false;
        const auto* cpu = reinterpret_cast<const uint8_t*>(address);
        gathered.assign(cpu, cpu + bytes);
        for (const auto& overlay : overlays) {
            const uint64_t first = std::max(address, overlay.address), last = std::min(address + bytes, overlay.address + overlay.size);
            if (first < last) std::fill(gathered.begin() + first - address, gathered.begin() + last - address, overlay.fill);
        }
        *buffer = 20;
        *offset = 32;
        return true;
    }
    void note_read(int, uint64_t, uint64_t) {}
    void skip_draw(int reason) { skipped = reason; }
    void run() {
@ROUTING@
        out_bytes = index_bytes;
        out_gpu = gpu_index;
        out_offset = gpu_index_offset;
        out_host = host_index;
        out_mirror = mirror_index;
        out_cached = cached_indices != nullptr;
        completed = true;
    }
    void overlay(size_t offset, size_t size) { overlays.push_back({d.index_address + offset, size}); }
};

int main() {
    Fixture mixed;
    mixed.overlay(64, 64);
    mixed.run();
    assert(mixed.completed && mixed.out_gpu == 20 && mixed.out_bytes == mixed.memory.size());
    assert(mixed.probe_bytes == mixed.memory.size() && mixed.gather_bytes == mixed.memory.size());
    assert(mixed.gathered[0] == 0x11 && mixed.gathered[63] == 0x11);
    assert(mixed.gathered[64] == 0xa5 && mixed.gathered[127] == 0xa5 && mixed.gathered[128] == 0x11);
    assert(!mixed.buffer_cache_.calls && !mixed.staging.calls);

    Fixture first_only;
    first_only.overlay(0, 2);
    first_only.run();
    assert(first_only.completed && first_only.out_gpu == 20 && first_only.gathers == 1);
    assert(first_only.gathered[0] == 0xa5 && first_only.gathered[2] == 0x11);

    Fixture all_gpu;
    all_gpu.overlay(0, all_gpu.memory.size());
    all_gpu.run();
    assert(all_gpu.completed && all_gpu.out_gpu == 10 && all_gpu.out_bytes == all_gpu.memory.size());
    assert(!all_gpu.gathers && !all_gpu.buffer_cache_.calls);

    Fixture cached;
    cached.buffer_cache_.available = true;
    cached.run();
    assert(cached.completed && cached.out_cached && cached.buffer_cache_.bytes == cached.memory.size());
    assert(!cached.out_gpu && !cached.out_host && !cached.staging.calls);
    Fixture host;
    host.run();
    assert(host.completed && host.out_host == 40 && host.staging.bytes == host.memory.size());
    assert(host.staging.data == host.memory);

    Fixture direct;
    direct.gpu_args = 0;
    direct.d.count = 3;
    direct.overlay(64, 64);
    direct.buffer_cache_.available = true;
    direct.run();
    assert(direct.completed && direct.out_bytes == 6 && direct.probe_bytes == 6 && direct.gather_bytes == 6);
    assert(direct.out_cached && direct.buffer_cache_.bytes == 6 && !direct.out_gpu);

    for (int type : {1, 2}) {
        Fixture tail(65);
        tail.d.index_type = type;
        tail.d.index_address += 4;
        tail.run();
        const size_t expected = 61 / (1u << type) * (1u << type);
        assert(tail.completed && tail.out_bytes == expected && tail.probe_bytes == expected);
    }
    Fixture limited((1 << 20) + 128);
    limited.buffer_cache_.available = true;
    limited.run();
    assert(limited.completed && limited.out_bytes == (1 << 20));
    Fixture fallback(kStagingChunk + 128);
    fallback.multi = fallback.buffer_cache_.available = true;
    fallback.run();
    assert(fallback.completed && fallback.out_bytes == kStagingChunk && fallback.buffer_cache_.bytes == kStagingChunk);

    Fixture wide(24 << 20);
    wide.multi = wide.window_available = true;
    wide.overlay(20 << 20, 8);
    wide.run();
    assert(wide.completed && wide.out_bytes == wide.memory.size() && wide.out_gpu == 20);
    assert(wide.gathered[(20 << 20) - 1] == 0x11 && wide.gathered[20 << 20] == 0xa5);
    Fixture mirrored(24 << 20);
    mirrored.multi = mirrored.window_available = mirrored.mirror_available = true;
    mirrored.run();
    assert(mirrored.completed && mirrored.out_bytes == mirrored.memory.size() && mirrored.out_mirror == 30);
    assert(!mirrored.buffer_cache_.calls && !mirrored.staging.calls);
    for (bool cache_available : {false, true}) {
        Fixture large_cpu(24 << 20);
        large_cpu.multi = large_cpu.window_available = true;
        large_cpu.buffer_cache_.available = cache_available;
        large_cpu.run();
        assert(large_cpu.completed && large_cpu.out_bytes == kStagingChunk && !large_cpu.out_gpu && !large_cpu.out_mirror);
        assert(large_cpu.probe_bytes == large_cpu.memory.size() && large_cpu.gather_bytes == large_cpu.memory.size());
        assert(large_cpu.buffer_cache_.bytes == kStagingChunk && large_cpu.out_cached == cache_available);
        if (cache_available) assert(!large_cpu.staging.calls);
        else assert(large_cpu.out_host == 40 && large_cpu.staging.bytes == kStagingChunk);
    }

    Fixture no_pool;
    no_pool.pool_available = false;
    no_pool.run();
    assert(!no_pool.completed && no_pool.skipped == 11 && !no_pool.probes && !no_pool.gathers);
    Fixture gather_failure;
    gather_failure.overlay(64, 64);
    gather_failure.gather_fail = true;
    gather_failure.run();
    assert(!gather_failure.completed && gather_failure.skipped == 11 && !gather_failure.buffer_cache_.calls);
    Fixture host_failure;
    host_failure.staging.fail = true;
    host_failure.run();
    assert(!host_failure.completed && host_failure.staging.calls == 1);
    std::cout << "Production mixed index window/overlay/cache/mirror routing checks passed.\n";
}
'''.replace("@ROUTING@", routing)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-mixed-index-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "mixed_index_stream_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("mixed_index_stream_test.exe" if os.name == "nt" else "mixed_index_stream_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
