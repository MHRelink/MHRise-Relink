"""Run the production tessellation emitter/domain reader with a small C++ host."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]
EDEN = ROOT / "runtime/eden/src"


def function(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth, end = 1, brace + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


def main():
    emitter = (EDEN / "shader_recompiler/backend/spirv/emit_spirv_context_get_set.cpp").read_text(encoding="utf-8")
    patches = (EDEN / "shader_recompiler/frontend/ir/patch.cpp").read_text(encoding="utf-8")
    program = (ROOT / "runtime/src/nnsdk/nvn/program.cpp").read_text(encoding="utf-8")
    bridge = (ROOT / "runtime/recompiler/nvn_shader.cpp").read_text(encoding="utf-8")
    runtime = (EDEN / "shader_recompiler/runtime_info.h").read_text(encoding="utf-8")
    executor = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    assert "runtime.tess_low_detail = options.tess_low_detail;" in bridge
    assert "bool tess_low_detail{};" in runtime
    assert "h.u32(o.tess_low_detail);" in function(program, "bool translation_key(")
    evaluation = function(executor, "if (s == static_cast<int>(Stage::TessEval)")
    assert "tess_domain(" in evaluation and "NVN_FLAG(" not in evaluation
    assert "(tes ? tes : vs)->shader.output_generics" in executor
    assert "(gs ? gs : tes ? tes : vs)->shader.output_generics" in executor
    methods = "\n".join(function(patches, signature) for signature in (
        "bool IsGeneric(", "u32 GenericPatchIndex(", "u32 GenericPatchElement("))
    harness = r'''
#include <algorithm>
#include <array>
#include <bit>
#include <cassert>
#include <cmath>
#include <cstring>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <unordered_map>
#include <utility>
#include <vector>
#include "shader_recompiler/frontend/ir/patch.h"
#include "shader_recompiler/stage.h"
#include "nvn_shader.h"

struct NotImplementedException : std::runtime_error {
    template<class... T> NotImplementedException(const char* text, T...) : std::runtime_error(text) {}
};
using InvalidArgument = NotImplementedException;
namespace Shader::IR {
@PATCH_METHODS@
}
using Shader::Stage;
namespace IR = Shader::IR;

struct Id {
    float value{};
    u32 root{}, index{};
};
struct EmitContext {
    Stage stage{Stage::TessellationControl};
    struct { bool tess_low_detail{}; } runtime_info;
    Id output_f32{}, U1{}, u32_zero_value{};
    std::array<Id, 2> F32{};
    Id output_tess_level_outer{0, 1}, output_tess_level_inner{0, 2};
    std::array<Id, 30> patches{};
    Id stored_pointer{}, stored_value{};
    u32 comparisons{}, selections{}, stores{};
    EmitContext() {
        for (u32 i = 0; i < patches.size(); ++i) patches[i].root = 100 + i;
    }
    Id Const(u32 value) { return {static_cast<float>(value)}; }
    Id Const(float value) { return {value}; }
    Id OpAccessChain(Id, Id root, Id index) { return {0, root.root, static_cast<u32>(index.value)}; }
    Id OpFOrdGreaterThan(Id, Id left, Id right) {
        ++comparisons;
        return {left.value > right.value ? 1.0f : 0.0f};
    }
    Id OpSelect(Id, Id condition, Id yes, Id no) {
        ++selections;
        return condition.value ? yes : no;
    }
    void OpStore(Id pointer, Id value) {
        ++stores;
        stored_pointer = pointer;
        stored_value = value;
    }
};
@EMIT_SET_PATCH@

namespace nvn {
struct ProgramStage { struct { std::vector<u32> spirv; } shader; };
int tess_domain(const ProgramStage&);
}
@TESS_DOMAIN@

static bool accurate{}, off{};
#define NVN_FLAG(name) (!strcmp(name, "tess_accurate") ? accurate : off)
static bool low_detail(u32 magic, u32 type, size_t bound) {
    std::array<u8, nvnshader::kNvnHeaderSize + sizeof(u32)> code{};
    const u32 header = type << 10;
    memcpy(code.data() + nvnshader::kNvnHeaderSize, &header, sizeof header);
    struct { uintptr_t code; } out{reinterpret_cast<uintptr_t>(code.data())};
    nvnshader::Options options;
    @LOW_DETAIL_OPTIONS@
    return options.tess_low_detail;
}

static void patch_values() {
    const float values[]{8.0f, -std::numeric_limits<float>::infinity(), -4.0f, -0.0f, 0.0f, 0.5f,
        1.0f, 1.001f, std::numeric_limits<float>::infinity(),
        std::bit_cast<float>(0x7fc00001u)};
    for (bool fast : {false, true}) {
        for (Stage stage : {Stage::TessellationControl, Stage::TessellationEval}) {
            // Every real patch field, including the last generic component.
            for (u32 p = 0; p <= static_cast<u32>(IR::Patch::Component119); ++p) {
                const auto patch = static_cast<IR::Patch>(p);
                const bool generic = IR::IsGeneric(patch);
                for (float value : values) {
                    EmitContext ctx;
                    ctx.stage = stage;
                    ctx.runtime_info.tess_low_detail = fast;
                    EmitSetPatch(ctx, patch, {value});
                    const bool limited = fast && stage == Stage::TessellationControl && !generic;
                    const float expected = limited && value > 1.0f ? 1.0f : value;
                    assert(std::bit_cast<u32>(ctx.stored_value.value) == std::bit_cast<u32>(expected));
                    assert(ctx.stores == 1);
                    assert(ctx.comparisons == (limited ? 1u : 0u));
                    assert(ctx.selections == (limited ? 1u : 0u));
                    const u32 root = generic ? 100 + IR::GenericPatchIndex(patch) : p < 4 ? 1 : 2;
                    const u32 index = generic ? IR::GenericPatchElement(patch) : p < 4 ? p : p - 4;
                    assert(ctx.stored_pointer.root == root && ctx.stored_pointer.index == index);
                }
            }
        }
    }
}

static nvn::ProgramStage control(u32 outer, u32 inner) {
    nvn::ProgramStage result;
    auto& words = result.shader.spirv;
    words.resize(5);
    words.insert(words.end(), {4u << 16 | 71u, 1, 11, 11, 4u << 16 | 71u, 2, 11, 12});
    for (u32 which = 0; which < 2; ++which) {
        for (u32 index = 0; index < (which ? inner : outer); ++index) {
            const u32 constant = 10 + index, pointer = 100 + which * 10 + index;
            words.insert(words.end(), {4u << 16 | 43u, 3, constant, index,
                5u << 16 | 65u, 4, pointer, which + 1, constant, 3u << 16 | 62u, pointer, 5});
        }
    }
    return result;
}

int main() {
    patch_values();
    for (bool use_accurate : {false, true}) {
        accurate = use_accurate;
        for (bool use_off : {false, true}) {
            off = use_off;
            for (u32 type = 0; type < 16; ++type) {
                for (u32 magic : {nvnshader::kNvnCodeMagic, nvnshader::kNvnComputeCodeMagic, 0u}) {
                    const size_t full = nvnshader::kNvnHeaderSize + sizeof(u32);
                    for (size_t bound : {size_t{0}, full - 1, full}) {
                        assert(low_detail(magic, type, bound) ==
                            (magic == nvnshader::kNvnCodeMagic && type == 2 && bound == full && !accurate && !off));
                    }
                }
            }
        }
    }
    assert(nvn::tess_domain(control(2, 0)) == 1);
    assert(nvn::tess_domain(control(3, 1)) == 2);
    assert(nvn::tess_domain(control(4, 2)) == 3);
    assert(nvn::tess_domain(control(0, 0)) == 0);
    nvn::ProgramStage malformed = control(4, 2);
    malformed.shader.spirv.push_back(0);
    assert(nvn::tess_domain(malformed) == 0);
    malformed.shader.spirv = {0, 0, 0, 0};
    assert(nvn::tess_domain(malformed) == 0);
    std::cout << "Production tessellation patch writes/domain/mode/wiring checks passed.\n";
}
'''
    replacements = {
        "PATCH_METHODS": methods,
        "EMIT_SET_PATCH": function(emitter, "void EmitSetPatch("),
        "TESS_DOMAIN": function(program, "int nvn::tess_domain("),
        "LOW_DETAIL_OPTIONS": function(program, "if (magic == nvnshader::kNvnCodeMagic"),
    }
    for key, value in replacements.items():
        harness = harness.replace("@" + key + "@", value)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-tessellation-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "tessellation_mode_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("tessellation_mode_test.exe" if os.name == "nt" else "tessellation_mode_test")
    recompiler = ROOT / "runtime/recompiler"
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", f"/I{EDEN}", f"/I{recompiler}",
                str(source), f"/Fo{run}/", f"/Fe{executable}"] if os.name == "nt" else
               [compiler, "-std=c++20", "-I", str(EDEN), "-I", str(recompiler), str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
