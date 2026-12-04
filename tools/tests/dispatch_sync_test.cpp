// Host contract test for emitted barriers; this does not execute a Vulkan device.
#include "nnsdk/nvn/resource_access.h"

#include <cassert>
#include <cstdio>
#include <initializer_list>
#include <vector>

struct RecordedBarrier {
    VkPipelineStageFlags from, to;
    VkAccessFlags writes, accesses;
};
static std::vector<RecordedBarrier> barriers;

static VKAPI_ATTR void VKAPI_CALL record_barrier(VkCommandBuffer, VkPipelineStageFlags from,
        VkPipelineStageFlags to, VkDependencyFlags flags, uint32_t count, const VkMemoryBarrier* memory,
        uint32_t buffers, const VkBufferMemoryBarrier*, uint32_t images, const VkImageMemoryBarrier*) {
    assert(!flags && count == 1 && !buffers && !images);
    assert(memory->sType == VK_STRUCTURE_TYPE_MEMORY_BARRIER && !memory->pNext);
    barriers.push_back({from, to, memory->srcAccessMask, memory->dstAccessMask});
}
PFN_vkCmdPipelineBarrier vkCmdPipelineBarrier = record_barrier;

static void check_chain(std::initializer_list<nvnshader::Resource> resources, bool indirect, bool marker,
                        VkPipelineStageFlags stages, VkAccessFlags accesses, VkAccessFlags writes) {
    using namespace nvn;
    using R = nvnshader::Resource;
    AccessScope dispatch{VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0};
    for (const R& r : resources) {
        dispatch.access |= r.kind == R::UniformBuffer ? VK_ACCESS_UNIFORM_READ_BIT : VK_ACCESS_SHADER_READ_BIT;
        if (shader_writes_storage(r)) dispatch.access |= VK_ACCESS_SHADER_WRITE_BIT;
    }
    if (indirect) {
        dispatch.stage |= VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT;
        dispatch.access |= VK_ACCESS_INDIRECT_COMMAND_READ_BIT;
    }
    if (marker) {
        dispatch.stage |= transfer_write.stage;
        dispatch.access |= transfer_write.access;
    }
    assert(dispatch.stage == stages && dispatch.access == accesses);
    const VkAccessFlags produced = dispatch.access & (VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT);
    assert(produced == writes);
    barriers.clear();
    sync_memory(VK_NULL_HANDLE, prior_writes, dispatch);
    sync_memory(VK_NULL_HANDLE, {dispatch.stage, produced}, later_access);
    assert(barriers.size() == 2);
    const auto& before = barriers[0];
    const auto& after = barriers[1];
    assert(before.from == VK_PIPELINE_STAGE_ALL_COMMANDS_BIT && before.writes == VK_ACCESS_MEMORY_WRITE_BIT);
    assert(before.to == stages && before.accesses == accesses);
    assert(after.from == stages && after.writes == writes);
    assert(after.to == VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
    assert(after.accesses == (VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT));
    assert((before.to & after.from & VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT) != 0);
}

int main() {
    using R = nvnshader::Resource;
    constexpr auto compute = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    constexpr auto read = VK_ACCESS_SHADER_READ_BIT;
    constexpr auto write = VK_ACCESS_SHADER_WRITE_BIT;
    R uniform{R::UniformBuffer}, storage{R::StorageBuffer}, sampled{R::Texture}, image{R::Image}, texel{R::ImageBuffer};
    storage.is_written = image.is_written = true;
    sampled.set = image.set = 1;

    check_chain({storage}, false, false, compute, read | write, write);
    check_chain({uniform}, false, false, compute, VK_ACCESS_UNIFORM_READ_BIT, 0);
    check_chain({sampled}, false, false, compute, read, 0);
    check_chain({image, texel}, false, false, compute, read | write, write);
    check_chain({uniform}, true, false, compute | VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT,
                VK_ACCESS_UNIFORM_READ_BIT | VK_ACCESS_INDIRECT_COMMAND_READ_BIT, 0);
    // Both compute_fill and breadcrumbs add this transfer scope without changing the chain.
    check_chain({uniform}, false, true, compute | VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_UNIFORM_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
    check_chain({storage}, true, true, compute | VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                read | write | VK_ACCESS_INDIRECT_COMMAND_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
                write | VK_ACCESS_TRANSFER_WRITE_BIT);
    std::puts("Dispatch barrier contract passed (host only; no Vulkan device used).");
}
