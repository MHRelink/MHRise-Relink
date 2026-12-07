"""Exercise production c2 synthesis, binding invalidation and command-buffer reset."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    state_start = production.index("    Staging::Alloc graphics_c2_[")
    state_end = production.index("    void wait_slot(", state_start)
    helper_start = production.index("Staging::Alloc Executor::graphics_c2(")
    helper_end = production.index("\nbool Executor::pending_shaders_ready()", helper_start)
    texture_start = production.index("                const auto stage =", production.index("std::is_same_v<T, cmd::BindTexture>"))
    texture_end = production.index("            } else if constexpr", texture_start)
    sampler_start = production.index("                const auto stage =", production.index("std::is_same_v<T, cmd::BindSampler>"))
    sampler_end = production.index("            } else if constexpr", sampler_start)
    reset = "    memset(graphics_c2_valid_, 0, sizeof graphics_c2_valid_);"
    assert reset in production[production.index("void Executor::begin()"):production.index("void Executor::finish()")]
    run = production[production.index("bool Executor::run("):production.index("void Executor::read_flags()")]
    assert run.index("read_flags();") < run.index("begin();") < run.index("finish();")
    assert 'separate_tables_ = !NVN_FLAG("no_split_tables");' in production
    assert "!driver_c0 && !driver_c2 && src ==" in production
    assert "auto a = graphics_c2(s, size, ubo_align);\n                if (!a.data) return;" in production

    harness = r'''
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <memory>
#include <vector>
using VkBuffer = uint64_t;
using VkDeviceSize = uint64_t;
constexpr int kStages = 6, kMaxTextures = 32;
constexpr uint32_t kTextureHandleBase = 0x168, kSamplerHandleBase = 0x568, kLowTextureHandleBase = 0x20;
uint32_t handle_texture_id(uint64_t h) { return uint32_t(h); }
uint32_t handle_sampler_id(uint64_t h) { return uint32_t(h >> 32); }
int from_nvn_stage(int stage) { return stage; }
struct StageBindings {
    uint64_t textures[kMaxTextures]{}, samplers[kMaxTextures]{}, combined_textures[kMaxTextures]{};
    bool combined[kMaxTextures]{};
};
namespace cmd {
struct BindTexture { int stage, index; uint64_t handle; bool combined; };
struct BindSampler { int stage, index; uint64_t handle; };
}
struct Staging {
    struct Alloc { VkBuffer buffer{}; VkDeviceSize offset{}; uint8_t* data{}; };
    struct Block { std::unique_ptr<uint8_t[]> data; size_t size; };
    std::vector<Block> blocks;
    uint64_t calls = 0, bytes = 0, next = 0;
    bool fail = false;
    Alloc alloc(VkDeviceSize size, VkDeviceSize alignment) {
        ++calls;
        if (fail) { fail = false; return {}; }
        auto data = std::make_unique<uint8_t[]>(size + 32);
        memset(data.get(), 0xcd, size + 32);
        next = (next + alignment - 1) / alignment * alignment;
        Alloc out{1, next, data.get()};
        next += size;
        bytes += size;
        blocks.push_back({std::move(data), size_t(size)});
        return out;
    }
    void check_guards() const {
        for (const auto& b : blocks)
            for (size_t i = 0; i < 32; ++i) assert(b.data[b.size + i] == 0xcd);
    }
};
struct Executor {
@STATE@
    Staging storage;
    Staging* staging_ = &storage;
    struct { StageBindings bindings[kStages]; } st_;
    bool separate_tables_ = true;
    uint64_t prof_copied_bytes_ = 0;
    void begin() {
@RESET@
    }
    void bind_texture(const cmd::BindTexture& v) {
@TEXTURE@
    }
    void bind_sampler(const cmd::BindSampler& v) {
@SAMPLER@
    }
};
@HELPER@
uint32_t word(const Staging::Alloc& a, size_t at) { uint32_t value; memcpy(&value, a.data + at, 4); return value; }
std::vector<uint8_t> bytes(const Staging::Alloc& a, size_t size) { return {a.data, a.data + size}; }
int main() {
    Executor e;
    e.begin();
    e.bind_texture({0, 0, 0x12345, false});
    e.bind_sampler({0, 0, 0x345});
    e.bind_texture({0, 31, uint64_t{0xabc} << 32 | 0x54321, true});
    auto first = e.graphics_c2(0, 416, 256);
    assert(first.data && first.offset % 256 == 0 && word(first, 0x168) == 0x12345);
    assert(word(first, 0x118) == (0x54321 | 0xabc00000));
    assert(word(first, 0) == 0 && word(first, 0x16c) == 0);
    const auto saved = bytes(first, 416);
    for (int i = 1; i < 1000; ++i) {
        e.bind_texture({0, 0, 0x12345, false});
        e.bind_sampler({0, 0, 0x345});
        e.bind_texture({0, 31, uint64_t{0xabc} << 32 | 0x54321, true});
        assert(e.graphics_c2(0, 416, 256).data == first.data);
    }
    assert(e.storage.calls == 1 && e.storage.bytes == 416 && e.prof_copied_bytes_ == 416);
    std::cout << "1000 unchanged 416-byte c2 reads: synthesis 1000 -> 1, allocations 1000 -> 1; initialized bytes 1792000 -> 416, staging snapshot bytes 416000 -> 416.\n";
    assert(e.graphics_c2(0, 400, 256).data == first.data);
    auto grown = e.graphics_c2(0, 0x700, 256);
    assert(grown.data != first.data && word(grown, 0x568) == 0x345 && bytes(first, 416) == saved);
    const auto grown_saved = bytes(grown, 0x700);
    auto other = e.graphics_c2(1, 416, 256);
    assert(other.data != first.data && word(other, 0x168) == 0);
    e.bind_texture({1, 0, 7, false});
    e.bind_texture({1, 31, 0x76543, false});
    e.bind_sampler({1, 31, 0x456});
    auto last_slot = e.graphics_c2(1, 0x700, 256);
    assert(word(last_slot, 0x260) == 0x76543 && word(last_slot, 0x660) == 0x456);
    assert(e.graphics_c2(0, 0x700, 256).data == grown.data);
    e.bind_texture({0, kMaxTextures, 7, false});
    e.bind_sampler({0, kMaxTextures, 7});
    assert(e.graphics_c2(0, 0x700, 256).data == grown.data);
    e.bind_texture({0, 0, 9, false});
    auto changed = e.graphics_c2(0, 416, 256);
    assert(changed.data != grown.data && word(changed, 0x168) == 9 && bytes(grown, 0x700) == grown_saved);
    const auto changed_saved = bytes(changed, 416);
    e.storage.fail = true;
    assert(!e.graphics_c2(0, 0x700, 256).data);
    assert(e.graphics_c2(0, 416, 256).data == changed.data && bytes(changed, 416) == changed_saved);
    e.bind_sampler({0, 0, 10});
    e.storage.fail = true;
    assert(!e.graphics_c2(0, 0x700, 256).data && e.graphics_c2_valid_[0] == 0);
    auto retried = e.graphics_c2(0, 0x700, 256);
    assert(retried.data != changed.data && word(retried, 0x568) == 10 && bytes(changed, 416) == changed_saved);
    e.bind_texture({0, 31, 0, true});
    assert(word(e.graphics_c2(0, 0x700, 256), 0x118) == 0);
    e.begin();
    auto next_command = e.graphics_c2(0, 416, 256);
    assert(next_command.data != retried.data && e.graphics_c2_valid_[1] == 0);
    e.separate_tables_ = false;
    e.begin();
    e.bind_texture({0, 0, uint64_t{3} << 32 | 11, true});
    auto joined = e.graphics_c2(0, 0x700, 256);
    assert(word(joined, 0x168) == 11 && word(joined, 0x20) == 0);
    e.bind_texture({0, 0, uint64_t{3} << 32 | 11, false});
    assert(e.graphics_c2(0, 0x700, 256).data == joined.data);
    e.separate_tables_ = true;
    e.begin();
    e.bind_texture({0, 0, uint64_t{4} << 32 | 12, true});
    auto split = e.graphics_c2(0, 0x700, 256);
    assert(word(split, 0x168) == 11 && word(split, 0x20) == (12 | 4 << 20));
    e.begin();
    for (uint64_t size = 16; size <= 0x700; size += 16) {
        auto prefix = e.graphics_c2(0, size, 256);
        assert(prefix.data && e.graphics_c2_valid_[0] == size);
        if (size >= 0x16c) assert(word(prefix, 0x168) == 11);
        if (size >= 0x24) assert(word(prefix, 0x20) == (12 | 4 << 20));
    }
    e.storage.check_guards();
    std::cout << "Production c2 checks passed: exact reuse, shortened/growing ranges, stage isolation, separate/combined handles, sampler changes, command reset, mode changes, failed allocations and snapshot immutability.\n";
}
'''
    for marker, value in {
        "STATE": production[state_start:state_end], "HELPER": production[helper_start:helper_end],
        "TEXTURE": production[texture_start:texture_end], "SAMPLER": production[sampler_start:sampler_end],
        "RESET": reset,
    }.items():
        harness = harness.replace(f"@{marker}@", value)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("D:/Temp/Codex/rise-graphics-c2-test")
    if os.name == "nt" and output.resolve().drive.upper() != "D:":
        raise SystemExit("Test output must stay on D:.")
    output.mkdir(parents=True, exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run_dir / "graphics_c2_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run_dir / ("graphics_c2_test.exe" if os.name == "nt" else "graphics_c2_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run_dir}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run_dir, check=True)
    subprocess.run([str(executable)], cwd=run_dir, check=True)


if __name__ == "__main__":
    main()
