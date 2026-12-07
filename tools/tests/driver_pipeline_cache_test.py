"""Exercise production driver-cache naming, compatibility, fallback and file writes."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/driver_pipeline_cache.cpp").read_text(encoding="utf-8")
    helpers = production[production.index("namespace {"):production.index("// La cabecera")]
    load = production[production.index("void DriverPipelineCache::load()"):production.index("// En otro hilo")]
    header = (ROOT / "runtime/src/nnsdk/nvn/driver_pipeline_cache.h").read_text(encoding="utf-8")
    header = header.replace('#pragma once', '').replace('#include "nnsdk/nvn/vk.h"', '')
    save = production[production.index("void DriverPipelineCache::save("):production.index("void DriverPipelineCache::merge(")]
    assert "write_file_paced(pipeline_cache_path(), data.data(), data.size())" in save
    assert "legacy_pipeline_cache_path()" not in save
    harness = r'''
#include <algorithm>
#include <cassert>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <mutex>
#include <string>
#include <thread>
#include <vector>
#include <fcntl.h>
#ifdef _WIN32
#include <io.h>
#include <sys/stat.h>
using ssize_t = intptr_t;
constexpr int O_CLOEXEC = 0;
int test_open(const char* path, int flags, int) {
    return _open(path, flags | _O_BINARY, _S_IREAD | _S_IWRITE);
}
#define open test_open
#define write _write
#define close _close
#define unlink _unlink
#define fsync _commit
#define fdatasync _commit
#else
#include <unistd.h>
#endif
constexpr size_t VK_UUID_SIZE = 16;
constexpr uint32_t VK_PIPELINE_CACHE_HEADER_VERSION_ONE = 1;
constexpr uint64_t VK_NULL_HANDLE = 0;
constexpr int VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO = 17, VK_SUCCESS = 0;
using VkPipelineCache = uint64_t;
using VkResult = int;
struct VkPipelineCacheCreateInfo {
    int sType; const void* pNext = nullptr; uint32_t flags = 0;
    size_t initialDataSize = 0; const void* pInitialData = nullptr;
};
namespace nvn {
struct VkContext {
    int device = 1;
    struct { uint32_t vendorID = 0x5143, deviceID = 0x840; uint8_t pipelineCacheUUID[16]{}; } props;
} context;
VkContext* vk() { return &context; }
bool no_warmup = false;
#define NVN_FLAG(name) no_warmup
#define NVN_LOG(...) ((void)0)
std::vector<std::vector<uint8_t>> inputs;
bool reject_data = false, reject_empty = false;
int vkCreatePipelineCache(int, const VkPipelineCacheCreateInfo* ci, void*, VkPipelineCache* out) {
    inputs.emplace_back();
    if (ci->initialDataSize) {
        assert(ci->pInitialData);
        const auto* bytes = static_cast<const uint8_t*>(ci->pInitialData);
        inputs.back().assign(bytes, bytes + ci->initialDataSize);
    } else assert(!ci->pInitialData);
    if ((ci->initialDataSize && reject_data) || (!ci->initialDataSize && reject_empty)) return -1;
    *out = 99; return VK_SUCCESS;
}
}
@HEADER@
namespace nvn {
@HELPERS@
@LOAD@
#ifdef _WIN32
#undef write
#endif
std::vector<uint8_t> blob(uint8_t marker) {
    std::vector<uint8_t> bytes(64, marker);
    const uint32_t header[] = {32, 1, context.props.vendorID, context.props.deviceID};
    memcpy(bytes.data(), header, sizeof header);
    memcpy(bytes.data() + 16, context.props.pipelineCacheUUID, VK_UUID_SIZE);
    return bytes;
}
void put(const std::string& path, const std::vector<uint8_t>& bytes) {
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    out.write(reinterpret_cast<const char*>(bytes.data()), bytes.size()); assert(out.good());
}
void check_load(const std::vector<uint8_t>& expected) {
    inputs.clear(); DriverPipelineCache cache; cache.load();
    assert(inputs.size() == 1 && inputs.front() == expected);
    assert(cache.take_warm_data() == (no_warmup ? std::vector<uint8_t>{} : expected));
}
}
int main(int argc, char** argv) {
    assert(argc == 2);
#ifdef _WIN32
    assert(_putenv_s("NIER_DATA", argv[1]) == 0);
#else
    assert(setenv("NIER_DATA", argv[1], 1) == 0);
#endif
    using namespace nvn;
    const std::string legacy = legacy_pipeline_cache_path();
    check_load({});
    for (size_t i = 0; i < VK_UUID_SIZE; ++i) context.props.pipelineCacheUUID[i] = uint8_t(i * 17);
    const auto uuid_a = context.props;
    const auto a = blob(0xa1);
    const std::string path_a = pipeline_cache_path();
    assert(std::filesystem::path(path_a).filename() ==
           "pipelines-00005143-00000840-00112233445566778899aabbccddeeff.bin");
    put(legacy, a); check_load(a);
    assert(!std::filesystem::exists(path_a));
    assert(write_file_paced(path_a, a.data(), a.size()));
    assert(!std::filesystem::exists(path_a + ".tmp"));
    // Every UUID byte and both device identifiers participate in isolation.
    for (size_t i = 0; i < VK_UUID_SIZE; ++i) {
        context.props = uuid_a; context.props.pipelineCacheUUID[i] ^= 1;
        assert(pipeline_cache_path() != path_a); check_load({});
    }
    context.props = uuid_a; ++context.props.vendorID;
    assert(pipeline_cache_path() != path_a); check_load({});
    context.props = uuid_a; ++context.props.deviceID;
    assert(pipeline_cache_path() != path_a); check_load({});
    context.props = uuid_a; context.props.pipelineCacheUUID[0] ^= 0xff;
    const auto uuid_b = context.props;
    const auto b = blob(0xb2);
    const std::string path_b = pipeline_cache_path();
    assert(write_file_paced(path_b, b.data(), b.size()));
    check_load(b);
    context.props = uuid_a; check_load(a);
    context.props = uuid_b; check_load(b);
    assert(read_pipeline_cache(legacy).empty());
    context.props = uuid_a;
    const auto newer_a = blob(0xa2);
    put(path_a, newer_a); check_load(newer_a); // exact identity precedes legacy
    no_warmup = true; check_load(newer_a); no_warmup = false;
    // Invalid exact files fall back to a compatible legacy file.
    for (size_t length : {size_t(0), size_t(16), size_t(32)}) {
        put(path_a, std::vector<uint8_t>(a.begin(), a.begin() + length)); check_load(a);
    }
    for (size_t offset : {size_t(0), size_t(4), size_t(8), size_t(12), size_t(16), size_t(31)}) {
        auto bad = a; bad[offset] ^= 0xff; put(path_a, bad); check_load(a);
    }
    std::filesystem::remove(legacy); check_load({});
    put(path_a, a); reject_data = true; inputs.clear();
    DriverPipelineCache rejected; rejected.load();
    assert(inputs.size() == 2 && inputs[0] == a && inputs[1].empty());
    assert(rejected.take_warm_data().empty());
    reject_empty = true; inputs.clear();
    DriverPipelineCache failed; failed.load();
    assert(inputs.size() == 2 && failed.take_warm_data().empty());
    assert(!write_file_paced(std::string(argv[1]) + "/missing/cache.bin", a.data(), a.size()));
    std::cout << "Production driver-cache checks passed: full identity isolation, A/B/A reuse, legacy compatibility, exact-file precedence, corrupt/truncated fallback, driver rejection, warmup flag and paced file writes.\n";
}
'''
    harness = harness.replace("@HEADER@", header).replace("@HELPERS@", helpers).replace("@LOAD@", load)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-driver-pipeline-cache-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "driver_pipeline_cache_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("driver_pipeline_cache_test.exe" if os.name == "nt" else "driver_pipeline_cache_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-pthread", "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable), str(run)], cwd=run, check=True)


if __name__ == "__main__":
    main()
