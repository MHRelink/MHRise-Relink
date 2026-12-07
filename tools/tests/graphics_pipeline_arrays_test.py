"""Compare the complete production graphics compiler with its former vector storage."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def declaration(text, name):
    start = text.index(f"struct {name} {{")
    return text[start:text.index("\n};", start) + 3]


def vulkan_headers():
    candidates = [ROOT / "runtime/external/Vulkan-Headers/include"]
    if sdk := os.environ.get("VULKAN_SDK"):
        candidates.append(Path(sdk) / "Include")
    for variable in ("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT"):
        if ndk := os.environ.get(variable):
            candidates.extend(Path(ndk).glob("toolchains/llvm/prebuilt/*/sysroot/usr/include"))
    sdks = [Path(value) for name in ("ANDROID_SDK_ROOT", "ANDROID_HOME")
            if (value := os.environ.get(name))]
    if local := os.environ.get("LOCALAPPDATA"):
        sdks.append(Path(local) / "Android/Sdk")
    for sdk in sdks:
        candidates.extend(sorted(sdk.glob("ndk/*/toolchains/llvm/prebuilt/*/sysroot/usr/include"), reverse=True))
    return next((path for path in candidates if (path / "vulkan/vulkan.h").is_file()), None)


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/pipeline_compiler.cpp").read_text(encoding="utf-8")
    start = production.index("VkResult make_graphics_pipeline(")
    current = production[start:production.index("\nVkResult make_compute_pipeline(", start)]
    # Revert only the storage substitutions. Both paths run the entire production function.
    replacements = [
        ("    if (key.color_count > 8) return VK_ERROR_INITIALIZATION_FAILED;\n", ""),
        ("    VkPipelineShaderStageCreateInfo stages[kStages];\n    uint32_t stage_count = 0;",
         "    std::vector<VkPipelineShaderStageCreateInfo> stages;"),
        ("        stages[stage_count++] = si;", "        stages.push_back(si);"),
        ("    VkVertexInputAttributeDescription attrs[16];\n    VkVertexInputBindingDescription binds[16];\n    uint32_t attrib_count = 0;",
         "    std::vector<VkVertexInputAttributeDescription> attrs;\n    std::vector<VkVertexInputBindingDescription> binds;"),
        ("        attrs[attrib_count] = {k, k, vertex_format(key.attribs[k].format), 0};",
         "        attrs.push_back({k, k, vertex_format(key.attribs[k].format), 0});"),
        ("        binds[attrib_count++] = {k, key.strides[k], key.divisors[k] ? VK_VERTEX_INPUT_RATE_INSTANCE : VK_VERTEX_INPUT_RATE_VERTEX};",
         "        binds.push_back({k, key.strides[k], key.divisors[k] ? VK_VERTEX_INPUT_RATE_INSTANCE : VK_VERTEX_INPUT_RATE_VERTEX});"),
        ("    vi.vertexBindingDescriptionCount = attrib_count;",
         "    vi.vertexBindingDescriptionCount = static_cast<uint32_t>(binds.size());"),
        ("    vi.pVertexBindingDescriptions = binds;", "    vi.pVertexBindingDescriptions = binds.data();"),
        ("    vi.vertexAttributeDescriptionCount = attrib_count;",
         "    vi.vertexAttributeDescriptionCount = static_cast<uint32_t>(attrs.size());"),
        ("    vi.pVertexAttributeDescriptions = attrs;", "    vi.pVertexAttributeDescriptions = attrs.data();"),
        ("    VkPipelineColorBlendAttachmentState blends[8];",
         "    std::vector<VkPipelineColorBlendAttachmentState> blends(key.color_count);"),
        ("    cb.pAttachments = blends;", "    cb.pAttachments = blends.data();"),
        ("    VkDynamicState dynamic[15] = {", "    VkDynamicState dyn[] = {"),
        ("    uint32_t dynamic_count = vk()->extended_dynamic_state ? 14 : 7;\n"
         "    if (vk()->vertex_input_dynamic_state) dynamic[dynamic_count++] = VK_DYNAMIC_STATE_VERTEX_INPUT_EXT;\n"
         "    dy.dynamicStateCount = dynamic_count;\n    dy.pDynamicStates = dynamic;",
         "    std::vector<VkDynamicState> dynamic(dyn, dyn + (vk()->extended_dynamic_state ? std::size(dyn) : 7));\n"
         "    if (vk()->vertex_input_dynamic_state) dynamic.push_back(VK_DYNAMIC_STATE_VERTEX_INPUT_EXT);\n"
         "    dy.dynamicStateCount = static_cast<uint32_t>(dynamic.size());\n    dy.pDynamicStates = dynamic.data();"),
        ("    pi.stageCount = stage_count;", "    pi.stageCount = static_cast<uint32_t>(stages.size());"),
        ("    pi.pStages = stages;", "    pi.pStages = stages.data();"),
    ]
    legacy = current
    for new, old in replacements:
        assert legacy.count(new) == 1, f"Production storage changed: {new}"
        legacy = legacy.replace(new, old)
    legacy = legacy.replace("make_graphics_pipeline(", "legacy_graphics_pipeline(", 1)
    state = (ROOT / "runtime/src/nnsdk/nvn/state.h").read_text(encoding="utf-8")
    structs = "\n".join(declaration(state, name) for name in
                        ("BlendState", "ColorState", "ChannelMaskState", "DepthStencilState", "PolygonState", "VertexAttribState"))
    key = declaration((ROOT / "runtime/src/nnsdk/nvn/pipeline_compiler.h").read_text(encoding="utf-8"), "PipelineKey")
    shader = (ROOT / "runtime/recompiler/nvn_shader.h").read_text(encoding="utf-8")
    stage = shader[shader.index("enum class Stage {"):shader.index("};", shader.index("enum class Stage {")) + 2]
    objects = (ROOT / "runtime/src/nnsdk/nvn/objects.h").read_text(encoding="utf-8")
    stage_count = next(line for line in objects.splitlines() if line.startswith("constexpr int kStages ="))
    stage_helper = production[production.index("VkShaderStageFlagBits vk_stage("):start]
    guard_types = "\n".join(next(line for line in production.splitlines() if line.startswith(f"constexpr int {name} ="))
                            for name in ("kGuardSlots", "kGuardNote"))
    guard_types += "\n" + declaration(production, "GuardNote") + "\n" + declaration(production, "Guard")
    harness = r'''
#include <vulkan/vulkan.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <bit>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <iostream>
#include <mutex>
#include <new>
#include <type_traits>
#include <unordered_set>
#include <vector>
static bool tracking;
static size_t allocations;
void* operator new(size_t size) {
    if (tracking) ++allocations;
    if (void* p = std::malloc(size ? size : 1)) return p;
    throw std::bad_alloc();
}
void* operator new[](size_t size) { return ::operator new(size); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete[](void* p, size_t) noexcept { std::free(p); }
template<class T> T handle(uintptr_t value) { return reinterpret_cast<T>(value); }
namespace nvnshader { @STAGE@ }
using nvnshader::Stage;
@STAGE_COUNT@
@STRUCTS@
@KEY@
struct VkContext {
    VkDevice device = handle<VkDevice>(11);
    bool vertex_input_dynamic_state{}, extended_dynamic_state{};
    VkPhysicalDeviceProperties props{};
} context;
VkContext* vk() { return &context; }
#define NVN_FLAG(name) false
VkFormat vertex_format(uint8_t n) { return static_cast<VkFormat>(100 + n); }
VkPrimitiveTopology vk_topology(int n) { return static_cast<VkPrimitiveTopology>(n); }
VkPolygonMode vk_polygon_mode(int n) { return static_cast<VkPolygonMode>(n); }
VkCullModeFlags vk_cull_mode(int n) { return static_cast<VkCullModeFlags>(n); }
VkCompareOp vk_compare_op(int n) { return static_cast<VkCompareOp>(n); }
VkStencilOp vk_stencil_op(int n) { return static_cast<VkStencilOp>(n); }
VkBlendFactor vk_blend_factor(int n) { return static_cast<VkBlendFactor>(n); }
VkBlendOp vk_blend_op(int n) { return static_cast<VkBlendOp>(n); }
struct FormatInfo { const char* name; };
const FormatInfo* format_info(int) { static const FormatInfo info{"test"}; return &info; }
@GUARD_TYPES@
Guard test_guard;
Guard* guard() { return &test_guard; }
@STAGE_HELPER@
@CURRENT@
@LEGACY@

// Compare fields without comparing structure padding or addresses of local arrays.
struct Record {
    std::array<uint64_t, 1024> words{};
    size_t used{};
    uint32_t calls{}, patches{};
    template<class T> void one(T value) {
        assert(used < words.size());
        if constexpr (std::is_pointer_v<T>) words[used++] = reinterpret_cast<uintptr_t>(value);
        else if constexpr (std::is_floating_point_v<T>) words[used++] = std::bit_cast<uint32_t>(value);
        else words[used++] = static_cast<uint64_t>(value);
    }
    template<class... T> void add(T... values) { (one(values), ...); }
    template<class T> void header(const T& value, VkStructureType type) {
        assert(value.sType == type && !value.pNext); add(value.sType, value.flags);
    }
} *active;
const PipelineKey* expected_key;
const std::array<VkShaderModule, kStages>* expected_modules;
uint64_t expected_inputs;
VkResult callback_result = VK_SUCCESS;
VkPipeline callback_pipeline = handle<VkPipeline>(99);
bool observed_guard_slot;
VKAPI_ATTR VkResult VKAPI_CALL record_create(VkDevice device, VkPipelineCache cache, uint32_t count,
        const VkGraphicsPipelineCreateInfo* infos, const VkAllocationCallbacks* allocator, VkPipeline* output) {
    assert(device == context.device && cache == handle<VkPipelineCache>(33) && count == 1 && !allocator);
    assert(output && !*output);
    auto& r = *active; ++r.calls; const auto& pi = infos[0]; const auto& key = *expected_key;
    r.header(pi, VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO);
    r.add(pi.stageCount); uint32_t stage_index = 0;
    for (int s = 0; s < kStages; ++s) if ((*expected_modules)[s] && s != static_cast<int>(Stage::Compute)) {
        assert(stage_index < pi.stageCount); const auto& stage = pi.pStages[stage_index++];
        r.header(stage, VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
        assert(stage.stage == vk_stage(static_cast<Stage>(s)) && stage.module == (*expected_modules)[s]);
        assert(stage.pName && std::strcmp(stage.pName, "main") == 0 && !stage.pSpecializationInfo);
        r.add(stage.stage, stage.module);
    }
    assert(pi.stageCount == stage_index);
    const auto& vi = *pi.pVertexInputState; r.header(vi, VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO);
    r.add(vi.vertexBindingDescriptionCount, vi.vertexAttributeDescriptionCount);
    const uint32_t attributes = context.vertex_input_dynamic_state ? 0 : std::popcount(expected_inputs & 0xFFFF);
    assert(vi.vertexBindingDescriptionCount == attributes && vi.vertexAttributeDescriptionCount == attributes);
    uint32_t attribute_index = 0;
    for (uint32_t i = 0; i < 16 && !context.vertex_input_dynamic_state; ++i) if (expected_inputs >> i & 1) {
        const auto& a = vi.pVertexAttributeDescriptions[attribute_index];
        const auto& b = vi.pVertexBindingDescriptions[attribute_index++];
        assert(a.location == i && a.binding == i && a.format == vertex_format(key.attribs[i].format) && a.offset == 0);
        assert(b.binding == i && b.stride == key.strides[i] &&
               b.inputRate == (key.divisors[i] ? VK_VERTEX_INPUT_RATE_INSTANCE : VK_VERTEX_INPUT_RATE_VERTEX));
        r.add(a.location, a.binding, a.format, a.offset, b.binding, b.stride, b.inputRate);
    }
    const auto& ia = *pi.pInputAssemblyState; r.header(ia, VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO);
    r.add(ia.topology, ia.primitiveRestartEnable, bool(pi.pTessellationState));
    if (pi.pTessellationState) {
        const auto& ts = *pi.pTessellationState; r.header(ts, VK_STRUCTURE_TYPE_PIPELINE_TESSELLATION_STATE_CREATE_INFO);
        r.add(ts.patchControlPoints); r.patches = ts.patchControlPoints;
    }
    const auto& vp = *pi.pViewportState; r.header(vp, VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO);
    r.add(vp.viewportCount, vp.scissorCount); assert(!vp.pViewports && !vp.pScissors);
    const auto& rs = *pi.pRasterizationState; r.header(rs, VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO);
    r.add(rs.depthClampEnable, rs.rasterizerDiscardEnable, rs.polygonMode, rs.cullMode, rs.frontFace, rs.depthBiasEnable,
          rs.depthBiasConstantFactor, rs.depthBiasClamp, rs.depthBiasSlopeFactor, rs.lineWidth);
    const auto& ms = *pi.pMultisampleState; r.header(ms, VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO);
    r.add(ms.rasterizationSamples, ms.sampleShadingEnable, ms.minSampleShading, ms.alphaToCoverageEnable, ms.alphaToOneEnable);
    assert(!ms.pSampleMask);
    const auto& ds = *pi.pDepthStencilState; r.header(ds, VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO);
    r.add(ds.depthTestEnable, ds.depthWriteEnable, ds.depthCompareOp, ds.depthBoundsTestEnable,
          ds.stencilTestEnable, ds.minDepthBounds, ds.maxDepthBounds);
    for (const auto& s : {ds.front, ds.back})
        r.add(s.failOp, s.passOp, s.depthFailOp, s.compareOp, s.compareMask, s.writeMask, s.reference);
    const auto& cb = *pi.pColorBlendState; r.header(cb, VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO);
    r.add(cb.logicOpEnable, cb.logicOp, cb.attachmentCount);
    for (float c : cb.blendConstants) r.add(c);
    assert(cb.attachmentCount == key.color_count && cb.attachmentCount <= 8);
    for (uint32_t i = 0; i < cb.attachmentCount; ++i) {
        const auto& b = cb.pAttachments[i];
        assert(b.blendEnable == ((key.color.blend_enable >> i) & 1) && b.colorWriteMask == ((key.masks.masks >> (4 * i)) & 15));
        r.add(b.blendEnable, b.srcColorBlendFactor, b.dstColorBlendFactor, b.colorBlendOp,
              b.srcAlphaBlendFactor, b.dstAlphaBlendFactor, b.alphaBlendOp, b.colorWriteMask);
    }
    const auto& dy = *pi.pDynamicState; r.header(dy, VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO);
    r.add(dy.dynamicStateCount);
    const std::array<VkDynamicState, 14> dynamic{
        VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR, VK_DYNAMIC_STATE_STENCIL_COMPARE_MASK,
        VK_DYNAMIC_STATE_STENCIL_WRITE_MASK, VK_DYNAMIC_STATE_STENCIL_REFERENCE, VK_DYNAMIC_STATE_BLEND_CONSTANTS,
        VK_DYNAMIC_STATE_DEPTH_BIAS, VK_DYNAMIC_STATE_CULL_MODE_EXT, VK_DYNAMIC_STATE_FRONT_FACE_EXT,
        VK_DYNAMIC_STATE_DEPTH_TEST_ENABLE_EXT, VK_DYNAMIC_STATE_DEPTH_WRITE_ENABLE_EXT, VK_DYNAMIC_STATE_DEPTH_COMPARE_OP_EXT,
        VK_DYNAMIC_STATE_STENCIL_TEST_ENABLE_EXT, VK_DYNAMIC_STATE_STENCIL_OP_EXT};
    const uint32_t base = context.extended_dynamic_state ? 14 : 7;
    assert(dy.dynamicStateCount == base + context.vertex_input_dynamic_state);
    for (uint32_t i = 0; i < base; ++i) assert(dy.pDynamicStates[i] == dynamic[i]);
    if (context.vertex_input_dynamic_state) assert(dy.pDynamicStates[base] == VK_DYNAMIC_STATE_VERTEX_INPUT_EXT);
    for (uint32_t i = 0; i < dy.dynamicStateCount; ++i) r.add(dy.pDynamicStates[i]);
    r.add(pi.layout, pi.renderPass, pi.subpass, pi.basePipelineHandle, pi.basePipelineIndex);
    if (test_guard.slots) {
        assert(test_guard.slots[0].load() != 0);
        const auto& note = *reinterpret_cast<const GuardNote*>(test_guard.notes);
        assert(note.vertex != 0 && std::strstr(note.text, "test")); observed_guard_slot = true;
    }
    *output = callback_pipeline; return callback_result;
}
struct Result { Record record; VkResult status; VkPipeline pipeline; size_t allocations; };
Result run(bool optimized, const PipelineKey& key, const std::array<VkShaderModule, kStages>& modules, uint64_t inputs) {
    Result result{}; result.pipeline = handle<VkPipeline>(123); active = &result.record;
    expected_key = &key; expected_modules = &modules; expected_inputs = inputs; allocations = 0; tracking = true;
    result.status = (optimized ? make_graphics_pipeline : legacy_graphics_pipeline)
        (key, modules.data(), inputs, handle<VkPipelineLayout>(22), handle<VkRenderPass>(44),
         handle<VkPipelineCache>(33), result.pipeline, record_create);
    tracking = false; result.allocations = allocations; return result;
}
Result compare(const PipelineKey& key, const std::array<VkShaderModule, kStages>& modules, uint64_t inputs, bool print = false) {
    auto old = run(false, key, modules, inputs); auto now = run(true, key, modules, inputs);
    assert(old.status == now.status && old.pipeline == now.pipeline && old.record.calls == now.record.calls);
    assert(old.record.used == now.record.used && old.record.words == now.record.words);
    assert(now.allocations == 0 && old.allocations > 0);
    if (print) std::cout << "ext=" << context.extended_dynamic_state << " vertex-input=" << context.vertex_input_dynamic_state
        << " colors=" << key.color_count << ": host allocations " << old.allocations << " -> " << now.allocations << '\n';
    return now;
}
int main() {
    PipelineKey key{}; key.color_count = 8; key.samples = VK_SAMPLE_COUNT_4_BIT;
    key.topology = 7; key.primitive_restart = 1; key.alpha_to_coverage = 1;
    key.polygon = {2, 1, 2, 4}; key.color.blend_enable = 0xA5; key.masks.masks = 0x87654321;
    key.depth_stencil = {1, 1, 3, 1, 2, 7, 1, 2, 3, 4, 5, 6};
    std::array<VkShaderModule, kStages> modules{};
    for (int s = 0; s < kStages; ++s) { key.stages[s] = 100 + s; modules[s] = handle<VkShaderModule>(200 + s); }
    for (uint8_t i = 0; i < 8; ++i) key.blend[i] = {i, uint8_t(i + 1), uint8_t(i + 2), uint8_t(i + 3),
                                                  uint8_t(i + 4), uint8_t(i % 4 + 1), uint8_t(i % 3 + 1), 0};
    for (uint32_t i = 0; i < 16; ++i) { key.attribs[i] = {uint8_t(i + 1), uint8_t(i % 4), uint16_t(i * 8)};
        key.strides[i] = 12 + i * 4; key.divisors[i] = i % 3; }
    context.props.limits.maxTessellationPatchSize = 32;
    for (bool ext : {false, true}) for (bool vi : {false, true}) {
        context.extended_dynamic_state = ext; context.vertex_input_dynamic_state = vi;
        for (uint32_t colors : {0u, 1u, 8u}) for (uint64_t inputs : {0ull, 0x8009ull, 0xFFFFull, 0xFFFF000000008009ull}) {
            key.color_count = colors; const auto result = compare(key, modules, inputs, inputs == 0xFFFF);
            assert(result.status == VK_SUCCESS && result.pipeline == callback_pipeline && result.record.calls == 1 && result.record.patches == 3);
        }
    }
    context.extended_dynamic_state = context.vertex_input_dynamic_state = false;
    for (int only = -1; only < kStages; ++only) {
        std::array<VkShaderModule, kStages> sparse{};
        if (only >= 0) sparse[only] = modules[only];
        compare(key, sparse, 0x8009);
    }
    for (uint32_t limit : {0u, 1u, 16u, 32u}) for (uint8_t patch : {uint8_t(0), uint8_t(1), uint8_t(7), uint8_t(255)}) {
        context.props.limits.maxTessellationPatchSize = limit; key.patch_size = patch;
        assert(compare(key, modules, 0).record.patches == std::clamp<uint32_t>(patch ? patch : 3, 1, std::max(1u, limit)));
    }
    key.stages[static_cast<int>(Stage::TessControl)] = key.stages[static_cast<int>(Stage::TessEval)] = 0;
    assert(compare(key, modules, 0).record.patches == 0);
    key.stages[static_cast<int>(Stage::TessEval)] = 102;
    assert(compare(key, modules, 0).record.patches != 0);
    for (VkResult status : {VK_SUCCESS, VK_ERROR_OUT_OF_HOST_MEMORY, VK_ERROR_INITIALIZATION_FAILED, VK_INCOMPLETE})
        for (VkPipeline pipeline : {VkPipeline{}, handle<VkPipeline>(99)}) {
            callback_result = status; callback_pipeline = pipeline; const auto result = compare(key, modules, 0xFFFF);
            assert(result.status == (status == VK_INCOMPLETE && pipeline ? VK_SUCCESS : status) && result.pipeline == pipeline);
        }
    callback_result = VK_SUCCESS; callback_pipeline = handle<VkPipeline>(99);
    std::array<std::atomic<uint64_t>, kGuardSlots> slots{};
    std::array<GuardNote, kGuardSlots> notes{};
    test_guard.slots = slots.data(); test_guard.notes = reinterpret_cast<char*>(notes.data());
    compare(key, modules, 0x8009); assert(observed_guard_slot);
    for (const auto& slot : slots) assert(slot.load() == 0);
    test_guard.skip.insert(notes[0].vertex); const auto skipped = compare(key, modules, 0x8009);
    assert(skipped.status == VK_ERROR_INITIALIZATION_FAILED && !skipped.pipeline && skipped.record.calls == 0);
    test_guard.skip.clear(); test_guard.slots = nullptr; test_guard.notes = nullptr;
    for (uint32_t count : {9u, UINT32_MAX}) {
        key.color_count = count; const auto invalid = run(true, key, modules, UINT64_MAX);
        assert(invalid.status == VK_ERROR_INITIALIZATION_FAILED && !invalid.pipeline && !invalid.record.calls && !invalid.allocations);
    }
    constexpr size_t storage = sizeof(VkPipelineShaderStageCreateInfo) * kStages +
        sizeof(VkVertexInputAttributeDescription) * 16 + sizeof(VkVertexInputBindingDescription) * 16 +
        sizeof(VkPipelineColorBlendAttachmentState) * 8 + sizeof(VkDynamicState) * 15;
    constexpr size_t former_stack = sizeof(std::vector<VkPipelineShaderStageCreateInfo>) +
        sizeof(std::vector<VkVertexInputAttributeDescription>) + sizeof(std::vector<VkVertexInputBindingDescription>) +
        sizeof(std::vector<VkPipelineColorBlendAttachmentState>) + sizeof(std::vector<VkDynamicState>) + sizeof(VkDynamicState) * 14;
    std::cout << "Fixed-array payload: " << storage << " bytes; former vector objects and dynamic array: "
              << former_stack << " bytes (excludes counters, padding and other function locals).\n";
    std::cout << "Whole production graphics compiler checks passed: Vulkan fields/order, four dynamic-state modes, "
        "zero/one/eight attachments, sparse/full inputs, stage filtering, tessellation, guard, errors/VK_INCOMPLETE, "
        "invalid attachment bounds and zero temporary-container allocations.\n";
}
'''
    for marker, value in (("@STAGE@", stage), ("@STAGE_COUNT@", stage_count), ("@STRUCTS@", structs),
                          ("@KEY@", key), ("@GUARD_TYPES@", guard_types), ("@STAGE_HELPER@", stage_helper),
                          ("@CURRENT@", current), ("@LEGACY@", legacy)):
        harness = harness.replace(marker, value)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-graphics-pipeline-arrays-test"
    output.mkdir(parents=True, exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    headers = vulkan_headers()
    if headers is None:
        raise SystemExit("Existing Vulkan headers are missing; set VULKAN_SDK, ANDROID_SDK_ROOT or ANDROID_NDK_HOME")
    # Copy just Vulkan headers so an Android sysroot cannot shadow the host C/C++ runtime headers.
    include = run_dir / "include"
    shutil.copytree(headers / "vulkan", include / "vulkan")
    if (headers / "vk_video").is_dir():
        shutil.copytree(headers / "vk_video", include / "vk_video")
    source = run_dir / "graphics_pipeline_arrays_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing; run from a configured compiler environment")
    executable = run_dir / ("graphics_pipeline_arrays_test.exe" if os.name == "nt" else "graphics_pipeline_arrays_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", f"/I{include}", str(source),
                f"/Fo{run_dir}/", f"/Fe{executable}"] if os.name == "nt" else
               [compiler, "-std=c++20", f"-I{include}", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run_dir, check=True)
    subprocess.run([str(executable)], cwd=run_dir, check=True)


if __name__ == "__main__":
    main()
