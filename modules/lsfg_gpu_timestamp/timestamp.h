// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "nnsdk/nvn/vk.h"

namespace nvn::lsfg {

// Same queue: finish earlier uniform reads before overwriting, then make the new time visible to compute.
inline void record_gpu_timestamp(VkCommandBuffer cmd, VkBuffer ubo, VkDeviceSize stride, VkDeviceSize offset,
                                 int count, int fixed_variant, float time) {
    VkMemoryBarrier mb{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
    mb.srcAccessMask = VK_ACCESS_UNIFORM_READ_BIT;
    mb.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 1, &mb, 0, nullptr,
                         0, nullptr);
    for (int v = 0; v < count; ++v) {
        if (v != fixed_variant) vkCmdUpdateBuffer(cmd, ubo, v * stride + offset, sizeof(time), &time);
    }
    mb.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    mb.dstAccessMask = VK_ACCESS_UNIFORM_READ_BIT;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 1, &mb, 0, nullptr,
                         0, nullptr);
}

}  // namespace nvn::lsfg
