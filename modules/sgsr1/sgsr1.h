#pragma once

#include "nnsdk/nvn/vk.h"

namespace nvn::sgsr1 {

bool record(VkCommandBuffer cmd, VkImageView source, VkExtent2D input, VkExtent2D viewport, VkImage target, VkFormat format,
            VkExtent2D output, VkOffset2D offset, VkExtent2D screen);
void forget_swapchain();

}  // namespace nvn::sgsr1
