"""Exercise the production diagnostic capture with bounded fake guest memory and I/O."""
from pathlib import Path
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
    program = (ROOT / "runtime/src/nnsdk/nvn/program.cpp").read_text(encoding="utf-8")
    cache = (ROOT / "runtime/src/nnsdk/nvn/spirv_cache.cpp").read_text(encoding="utf-8")
    start = program.index("constexpr size_t kFrameShaderCodeLimit")
    end = program.index("bool write_frame_shader_file(", start)
    harness = r'''
#include <algorithm>
#include <cassert>
#include <cerrno>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <iostream>
#include <limits>
#include <map>
#include <mutex>
#include <string>
#include <unordered_set>
#include <vector>
#include "nnsdk/nvn/shader_pack.h"

namespace nvn::spirv_cache {
struct Key { uint64_t a = 0, b = 0; bool operator==(const Key&) const = default; };
struct KeyHash { size_t operator()(const Key& k) const { return static_cast<size_t>(k.a ^ k.b * 0x9e3779b97f4a7c15ULL); } };
class Hasher {
    uint64_t a_ = 0xcbf29ce484222325ULL, b_ = 0x6a09e667f3bcc909ULL;
public:
    void bytes(const void*, size_t);
    void u64(uint64_t value) { bytes(&value, sizeof value); }
    Key key() const { return {a_, b_}; }
};
@HASHER@
}
namespace nvn {
struct ProgramStage { uint64_t code{}, print{}, constants{}; uint32_t constants_size{}; const void* control{}; };
void dump_frame_shader(const ProgramStage&, uint64_t);
}
std::vector<std::string> logs;
std::map<std::string, std::vector<uint8_t>> files;
std::map<const uint8_t*, size_t> readable;
std::map<uint64_t, size_t> pools;
size_t code_reads{}, write_calls{};
bool short_code{}, short_control{}, mutate_code{}, fail_write{};
const uint8_t* current_code{};

void capture_log(const char* format, ...) {
    char text[1400];
    va_list args;
    va_start(args, format);
    vsnprintf(text, sizeof text, format, args);
    va_end(args);
    logs.emplace_back(text);
}
#define NVN_LOG(...) capture_log(__VA_ARGS__)
int mkdir(const char*, int) { return 0; }
size_t safe_copy(void* target, const void* source, size_t size) {
    const auto* bytes = static_cast<const uint8_t*>(source);
    const auto region = readable.find(bytes);
    assert(region != readable.end());
    assert(size <= region->second);  // proves the production path requested no source overrun
    const bool code = bytes == current_code;
    if (code) {
        ++code_reads;
        if (mutate_code && code_reads == 2) const_cast<uint8_t*>(bytes)[0] ^= 1;
    }
    const size_t count = size - ((code ? short_code : short_control) ? 1 : 0);
    memcpy(target, source, count);
    return count;
}
size_t code_bound(uint64_t code) { return pools.at(code); }
bool write_frame_shader_file(const std::string& path, const std::vector<uint8_t>& bytes, size_t& written) {
    ++write_calls;
    written = fail_write ? 0 : bytes.size();
    if (fail_write) return false;
    files[path] = bytes;
    return true;
}
@STATE_AND_PRINT@
@CAPTURE@

struct Fixture {
    std::vector<uint8_t> code, control;
    nvn::ProgramStage stage;
    Fixture(size_t size, uint32_t begin, uint32_t end) : code(size), control(nvn::shader_pack::kControlBytes) {
        for (size_t i = 0; i < size; ++i) code[i] = static_cast<uint8_t>(i * 17 + 1);
        memcpy(control.data() + 0x700, &begin, sizeof begin);
        memcpy(control.data() + 0x704, &end, sizeof end);
        stage.code = reinterpret_cast<uint64_t>(code.data());
        stage.control = control.data();
        if (end > begin) stage.constants = stage.code + begin, stage.constants_size = end - begin;
        stage.print = frame_shader_print(code.data(), std::min<size_t>(begin, size));
        readable[code.data()] = code.size();
        readable[control.data()] = control.size();
        pools[stage.code] = code.size();
    }
    ~Fixture() {
        readable.erase(code.data()); readable.erase(control.data()); pools.erase(stage.code);
    }
    void capture(uint64_t frame) {
        current_code = code.data(); code_reads = 0;
        nvn::dump_frame_shader(stage, frame);
    }
};
size_t completed() {
    return std::count_if(logs.begin(), logs.end(), [](const std::string& line) { return line.find("status=complete ") != line.npos; });
}
bool logged(const char* needle) {
    return std::any_of(logs.begin(), logs.end(), [&](const std::string& line) { return line.find(needle) != line.npos; });
}
void reset_observations() { logs.clear(); files.clear(); write_calls = 0; }

int main() {
    assert(frame_shader_print(reinterpret_cast<const uint8_t*>("a"), 1) == 0xaf63dc4c8601ec8cULL);
    Fixture large(103424, 103168, 103424);
    large.capture(1);
    assert(completed() == 1 && files.size() == 2);
    bool full_code = false, full_control = false;
    for (const auto& [path, bytes] : files) {
        assert(path.starts_with("/storage/emulated/0/NieR-volcados/f1_p"));
        assert(path.find("_h") != path.npos);
        if (path.ends_with("_ctrl.code")) full_control = bytes == large.control;
        else full_code = bytes == large.code;
    }
    assert(full_code && full_control && logged("constants_bytes=256"));
    large.capture(1);
    assert(completed() == 1 && write_calls == 2);
    Fixture relocated(103424, 103168, 103424);
    relocated.capture(1);
    assert(completed() == 1);  // content deduplication works across guest addresses
    relocated.code[103168] ^= 1;
    relocated.capture(1);
    assert(completed() == 2 && !logged("status=print_mismatch"));  // constants are in content identity
    relocated.control[16] ^= 1;
    relocated.capture(1);
    assert(completed() == 3);  // control header is in content identity
    relocated.control[0x830] ^= 1;
    relocated.capture(1);
    assert(completed() == 4);  // retain the full 0x880 control, including fields past current translator reads
    relocated.stage.print ^= 1;
    relocated.capture(1);
    assert(completed() == 4 && logged("status=print_mismatch"));  // mismatch logged even on content dedup
    relocated.capture(2);
    assert(completed() == 5 && logged("print_state=mismatch"));  // per-frame capture state resets

    reset_observations();
    Fixture small(256, 256, 256);
    pools[small.stage.code] = 255;
    small.capture(3);
    assert(!completed() && !code_reads && logged("pool_bound_truncates"));
    pools[small.stage.code] = 256;
    short_code = true; small.capture(3); short_code = false;
    assert(!completed() && logged("short_code_read"));
    short_control = true; small.capture(3); short_control = false;
    assert(!completed() && logged("short_control_read"));
    mutate_code = true; small.capture(3); mutate_code = false;
    assert(!completed() && logged("changed_or_short_verification_snapshot"));
    small.stage.constants = small.stage.code + 255;
    small.capture(3);
    assert(!completed() && logged("stage_constants_disagree"));
    small.stage.constants = 0;
    fail_write = true; small.capture(3); fail_write = false;
    assert(!completed() && logged("reason=file_write"));
    small.capture(3);
    assert(completed() == 1);  // failed write does not poison dedup/retry

    reset_observations();
    Fixture too_large((1u << 20) + 1, (1u << 20) + 1, (1u << 20) + 1);
    too_large.capture(4);
    Fixture bad_constants(512, 256, 255);
    bad_constants.capture(4);
    assert(!completed() && !write_calls && logged("invalid_code_or_constants_length"));

    reset_observations();
    for (unsigned value = 0; value < 1026; ++value) {
        small.code[0] = static_cast<uint8_t>(value);
        small.code[1] = static_cast<uint8_t>(value >> 8);
        small.stage.print = frame_shader_print(small.code.data(), small.code.size());
        small.capture(5);
    }
    assert(completed() == 1024 && write_calls == 2048 && logged("status=limit unique=1024"));

    reset_observations();
    Fixture max_size((1u << 20) + (1u << 16), 1u << 20, (1u << 20) + (1u << 16));
    const size_t budget_count = (32u << 20) / (max_size.code.size() + max_size.control.size());
    for (unsigned value = 0; value < budget_count + 2; ++value) {
        max_size.code[0] = static_cast<uint8_t>(value);
        max_size.stage.print = frame_shader_print(max_size.code.data(), 1u << 20);
        max_size.capture(6);
    }
    assert(completed() == budget_count && write_calls == budget_count * 2 && logged("status=limit requested_bytes="));
    reset_observations();
    short_control = true;
    for (unsigned i = 0; i < 40; ++i) small.capture(7);
    short_control = false;
    assert(!completed() && logged("failures=32"));
    std::cout << "Production frame shader capture checks passed: complete >64KiB code/constants, stable snapshots, content dedup, metadata mismatch, bounded reads, write retry, frame reset, 1024/32MiB/failure limits.\n";
}
'''
    harness = (harness.replace("@HASHER@", function(cache, "void Hasher::bytes("))
               .replace("@STATE_AND_PRINT@", program[start:end])
               .replace("@CAPTURE@", function(program, "void nvn::dump_frame_shader(")))
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-frame-shader-dump-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "frame_shader_dump_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("frame_shader_dump_test.exe" if os.name == "nt" else "frame_shader_dump_test")
    includes = ROOT / "runtime/src"
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", f"/I{includes}", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", "-I", str(includes), str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
