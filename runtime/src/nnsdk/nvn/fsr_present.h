#pragma once

#include "nnsdk/nvn/vk.h"

namespace nvn::fsr_present {

// Prepare the swapchain attachment before EASU is recorded, so failure can use the copy path cleanly.
bool prepare(VkImage image, VkFormat format, VkExtent2D screen);
bool record(VkCommandBuffer cmd, VkImage image, VkExtent2D screen, VkImageView source, VkExtent2D picture,
            VkOffset2D offset, float sharpness);

// Call after the queue is idle and before destroying its swapchain images.
void forget_swapchain();

}  // namespace nvn::fsr_present
