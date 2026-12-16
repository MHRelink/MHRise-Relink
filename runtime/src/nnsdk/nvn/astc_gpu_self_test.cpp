#include "nnsdk/nvn/astc_gpu_self_test.h"

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <span>
#include <thread>

#if defined(ASTC_GPU_SELF_TEST_HOST_TEST)
#include <cassert>
#else
#include <cstdio>
#include "astcenc.h"
#include "nnsdk/nvn/commands.h"
#include "nnsdk/runtime.h"
#endif

namespace nvn::astc_gpu_self_test {

Comparison compare_rgba(std::span<const uint8_t> expected, std::span<const uint8_t> actual) {
    Comparison result;
    if (expected.empty() || expected.size() != actual.size() || expected.size() % 4) return result;
    std::array<uint64_t, 4> sums{};
    for (size_t i = 0; i < expected.size(); i++) {
        const uint8_t delta = static_cast<uint8_t>(std::abs(int(expected[i]) - int(actual[i])));
        sums[i & 3] += delta;
        result.max_delta = std::max(result.max_delta, delta);
    }
    for (size_t channel = 0; channel < sums.size(); channel++)
        result.mae[channel] = double(sums[channel]) / (expected.size() / 4);
    result.valid = true;
    return result;
}

bool Comparison::passes() const {
    return valid && max_delta <= 96 && std::all_of(mae.begin(), mae.end(), [](double value) { return value <= 6.0; });
}

}  // namespace nvn::astc_gpu_self_test

#if defined(ASTC_GPU_SELF_TEST_HOST_TEST)

int main() {
    using nvn::astc_gpu_self_test::compare_rgba;
    std::array<uint8_t, 32 * 32 * 4> expected{}, actual{};
    assert(compare_rgba(expected, actual).passes());
    actual[0] = 96;
    assert(compare_rgba(expected, actual).passes());
    actual[0] = 97;
    assert(!compare_rgba(expected, actual).passes());
    actual.fill(0);
    for (size_t i = 0; i < actual.size(); i += 4) actual[i] = 7;
    assert(!compare_rgba(expected, actual).passes());
    assert(!compare_rgba(std::span<const uint8_t>(expected).first(3), actual).valid);
    assert(!compare_rgba(expected, std::span<const uint8_t>(actual).first(4)).valid);
}

#else

namespace nvn::astc_gpu_self_test {

namespace {

constexpr uint32_t kWidth = 32, kHeight = 32, kBlocks = 64;
constexpr size_t kInputBytes = size_t{kWidth} * kHeight * 4;
constexpr size_t kBlockBytes = size_t{kBlocks} * 16;

struct HostBuffer {
    VkDevice device = VK_NULL_HANDLE;
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    uint8_t* mapped = nullptr;

    void destroy() {
        if (mapped) vkUnmapMemory(device, memory);
        if (buffer) vkDestroyBuffer(device, buffer, nullptr);
        if (memory) vkFreeMemory(device, memory, nullptr);
        mapped = nullptr;
        buffer = VK_NULL_HANDLE;
        memory = VK_NULL_HANDLE;
    }
};

struct Resources {
    VkDevice device = VK_NULL_HANDLE;
    VkCommandPool command_pool = VK_NULL_HANDLE;
    VkCommandBuffer command = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    VkDescriptorPool descriptor_pool = VK_NULL_HANDLE;
    VkDescriptorSet set = VK_NULL_HANDLE;
    HostBuffer input, output;

    ~Resources() {
        if (descriptor_pool) vkDestroyDescriptorPool(device, descriptor_pool, nullptr);
        if (command_pool) vkDestroyCommandPool(device, command_pool, nullptr);
        if (fence) vkDestroyFence(device, fence, nullptr);
        input.destroy();
        output.destroy();
    }
};

uint32_t host_coherent_type(const VkContext& context, uint32_t bits) {
    constexpr VkMemoryPropertyFlags required = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    for (uint32_t i = 0; i < context.memory.memoryTypeCount; i++)
        if ((bits & (1u << i)) && (context.memory.memoryTypes[i].propertyFlags & required) == required) return i;
    return UINT32_MAX;
}

bool create_buffer(const VkContext& context, VkDeviceSize size, HostBuffer& out) {
    out.device = context.device;
    VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bi.size = size;
    bi.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
    bi.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vkCreateBuffer(context.device, &bi, nullptr, &out.buffer) != VK_SUCCESS) return false;

    VkMemoryRequirements requirements{};
    vkGetBufferMemoryRequirements(context.device, out.buffer, &requirements);
    const uint32_t type = host_coherent_type(context, requirements.memoryTypeBits);
    if (type == UINT32_MAX) return false;
    VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    ai.allocationSize = requirements.size;
    ai.memoryTypeIndex = type;
    if (vkAllocateMemory(context.device, &ai, nullptr, &out.memory) != VK_SUCCESS ||
        vkBindBufferMemory(context.device, out.buffer, out.memory, 0) != VK_SUCCESS ||
        vkMapMemory(context.device, out.memory, 0, requirements.size, 0, reinterpret_cast<void**>(&out.mapped)) != VK_SUCCESS)
        return false;
    return true;
}

bool create_resources(const VkContext& context, VkDescriptorSetLayout layout, Resources& r) {
    r.device = context.device;
    if (!create_buffer(context, kInputBytes, r.input) || !create_buffer(context, kBlockBytes, r.output)) return false;

    for (uint32_t y = 0; y < kHeight; y++)
        for (uint32_t x = 0; x < kWidth; x++) {
            uint8_t* p = r.input.mapped + (size_t{y} * kWidth + x) * 4;
            p[0] = static_cast<uint8_t>(24 + 6 * x);
            p[1] = static_cast<uint8_t>(24 + 6 * y);
            p[2] = static_cast<uint8_t>(48 + 3 * (x + y));
            p[3] = 255;
        }

    VkCommandPoolCreateInfo pci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    pci.queueFamilyIndex = context.queue_family;
    if (vkCreateCommandPool(context.device, &pci, nullptr, &r.command_pool) != VK_SUCCESS) return false;
    VkCommandBufferAllocateInfo cai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    cai.commandPool = r.command_pool;
    cai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    cai.commandBufferCount = 1;
    if (vkAllocateCommandBuffers(context.device, &cai, &r.command) != VK_SUCCESS) return false;

    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    fi.flags = VK_FENCE_CREATE_SIGNALED_BIT;
    if (vkCreateFence(context.device, &fi, nullptr, &r.fence) != VK_SUCCESS) return false;
    const VkDescriptorPoolSize pool_size{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 2};
    VkDescriptorPoolCreateInfo dpi{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    dpi.maxSets = 1;
    dpi.poolSizeCount = 1;
    dpi.pPoolSizes = &pool_size;
    if (vkCreateDescriptorPool(context.device, &dpi, nullptr, &r.descriptor_pool) != VK_SUCCESS) return false;
    VkDescriptorSetAllocateInfo dai{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    dai.descriptorPool = r.descriptor_pool;
    dai.descriptorSetCount = 1;
    dai.pSetLayouts = &layout;
    if (vkAllocateDescriptorSets(context.device, &dai, &r.set) != VK_SUCCESS) return false;

    const VkDescriptorBufferInfo infos[2] = {{r.input.buffer, 0, kInputBytes}, {r.output.buffer, 0, kBlockBytes}};
    VkWriteDescriptorSet writes[2] = {{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET}, {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET}};
    for (uint32_t i = 0; i < 2; i++) {
        writes[i].dstSet = r.set;
        writes[i].dstBinding = i;
        writes[i].descriptorCount = 1;
        writes[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        writes[i].pBufferInfo = &infos[i];
    }
    vkUpdateDescriptorSets(context.device, 2, writes, 0, nullptr);
    return true;
}

bool record(const VkContext& context, VkPipelineLayout layout, VkPipeline pipeline, Resources& r) {
    VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (vkBeginCommandBuffer(r.command, &bi) != VK_SUCCESS) return false;

    VkBufferMemoryBarrier host[2] = {{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER}, {VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER}};
    host[0].srcAccessMask = host[1].srcAccessMask = VK_ACCESS_HOST_WRITE_BIT;
    host[0].dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    host[1].dstAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
    host[0].srcQueueFamilyIndex = host[0].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    host[1].srcQueueFamilyIndex = host[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    host[0].buffer = r.input.buffer;
    host[0].size = kInputBytes;
    host[1].buffer = r.output.buffer;
    host[1].size = kBlockBytes;
    vkCmdPipelineBarrier(r.command, VK_PIPELINE_STAGE_HOST_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr, 2,
                         host, 0, nullptr);
    vkCmdBindPipeline(r.command, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
    vkCmdBindDescriptorSets(r.command, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 1, &r.set, 0, nullptr);
    constexpr uint32_t params[3] = {8, 8, 1};
    vkCmdPushConstants(r.command, layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof params, params);
    vkCmdDispatch(r.command, 1, 1, 1);

    VkBufferMemoryBarrier readback{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
    readback.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
    readback.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
    readback.srcQueueFamilyIndex = readback.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    readback.buffer = r.output.buffer;
    readback.size = kBlockBytes;
    vkCmdPipelineBarrier(r.command, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, 0, nullptr, 1,
                         &readback, 0, nullptr);
    return vkEndCommandBuffer(r.command) == VK_SUCCESS && context.device != VK_NULL_HANDLE;
}

VkResult submit_and_wait(const VkContext& context, Resources& r, bool& submitted) {
    submitted = false;
    if (vkResetFences(context.device, 1, &r.fence) != VK_SUCCESS) return VK_ERROR_UNKNOWN;
    VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    si.commandBufferCount = 1;
    si.pCommandBuffers = &r.command;
    VkResult result;
    {
        std::lock_guard lock(vk_queue_mutex());
        result = vkQueueSubmit(context.queue, 1, &si, r.fence);
    }
    if (result != VK_SUCCESS) return result;
    submitted = true;
    result = vkWaitForFences(context.device, 1, &r.fence, VK_TRUE, 2'000'000'000ull);
    if (result == VK_TIMEOUT) result = vkWaitForFences(context.device, 1, &r.fence, VK_TRUE, 10'000'000'000ull);
    return result;
}

void defer_cleanup(std::unique_ptr<Resources> resources, VkPipeline pipeline) {
    Resources* pending = resources.release();
    VkDevice device = pending->device;
    try {
        std::thread([r = pending, device, pipeline] {
            std::unique_ptr<Resources> owned(r);
            for (;;) {
                const VkResult result = vkWaitForFences(device, 1, &owned->fence, VK_TRUE, 10'000'000'000ull);
                if (result == VK_SUCCESS || result == VK_ERROR_DEVICE_LOST) break;
            }
            vkDestroyPipeline(device, pipeline, nullptr);
            owned.reset();
        }).detach();
    } catch (...) {
        // Keep submitted objects and the pipeline alive if the cleanup thread cannot be created.
    }
}

bool decode_and_compare(const uint8_t* blocks, const uint8_t* input, Comparison& comparison) {
    astcenc_config config{};
    if (astcenc_config_init(ASTCENC_PRF_LDR, 4, 4, 1, ASTCENC_PRE_FASTEST, 0, &config) != ASTCENC_SUCCESS) return false;
    astcenc_context* decoder = nullptr;
    if (astcenc_context_alloc(&config, 1, &decoder, nullptr) != ASTCENC_SUCCESS) return false;
    std::array<uint8_t, kInputBytes> decoded{};
    astcenc_image image{kWidth, kHeight, 1, ASTCENC_TYPE_U8, nullptr};
    void* slices[1] = {decoded.data()};
    image.data = slices;
    const astcenc_swizzle swizzle{ASTCENC_SWZ_R, ASTCENC_SWZ_G, ASTCENC_SWZ_B, ASTCENC_SWZ_A};
    const astcenc_error error = astcenc_decompress_image(decoder, blocks, kBlockBytes, &image, &swizzle, 0);
    astcenc_context_free(decoder);
    if (error != ASTCENC_SUCCESS) return false;
    comparison = compare_rgba(std::span<const uint8_t>(input, kInputBytes), decoded);
    return comparison.passes();
}

}  // namespace

Result run(VkContext* context, VkDescriptorSetLayout set_layout, VkPipelineLayout pipeline_layout, VkPipeline pipeline) {
    if (!context || !set_layout || !pipeline_layout || !pipeline) return Result::Fail;
    auto resources = std::make_unique<Resources>();
    if (!create_resources(*context, set_layout, *resources)) return Result::Fail;

    for (int attempt = 0; attempt < 2; attempt++) {
        memset(resources->output.mapped, 0, kBlockBytes);
        if (attempt && vkResetCommandBuffer(resources->command, 0) != VK_SUCCESS) return Result::Fail;
        if (!record(*context, pipeline_layout, pipeline, *resources)) return Result::Fail;
        bool submitted = false;
        const VkResult result = submit_and_wait(*context, *resources, submitted);
        if (result != VK_SUCCESS) {
            if (submitted) {
                defer_cleanup(std::move(resources), pipeline);
                NVN_LOG("ASTC GPU self-test fence wait failed (%s); deferred cleanup\n", vk_result_name(result));
                return Result::Deferred;
            }
            NVN_LOG("ASTC GPU self-test submit failed (%s)\n", vk_result_name(result));
            return Result::Fail;
        }
        const auto* blocks = resources->output.mapped;
        if (std::all_of(blocks, blocks + kBlockBytes, [](uint8_t value) { return value == 0; })) {
            if (!attempt) continue;
            NVN_LOG("ASTC GPU self-test returned zero blocks twice\n");
            return Result::Fail;
        }
        Comparison comparison;
        if (!decode_and_compare(blocks, resources->input.mapped, comparison)) {
            NVN_LOG("ASTC GPU self-test mismatch: MAE %.2f/%.2f/%.2f/%.2f, max %u\n",
                    comparison.mae[0], comparison.mae[1], comparison.mae[2], comparison.mae[3], comparison.max_delta);
            return Result::Fail;
        }
        NVN_LOG("ASTC GPU self-test passed: 64 blocks, 1024 bytes, MAE %.2f/%.2f/%.2f/%.2f, max %u\n",
                comparison.mae[0], comparison.mae[1], comparison.mae[2], comparison.mae[3], comparison.max_delta);
        return Result::Pass;
    }
    return Result::Fail;
}

}  // namespace nvn::astc_gpu_self_test
#endif
