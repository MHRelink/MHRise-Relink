#pragma once

#include <volk.h>

#include <cstdint>

namespace nvn {
struct VkContext;
struct Window;
}  // namespace nvn

namespace nvn::present_grid {

// Fill display-timing metadata for this present. False means present without VkPresentTimesInfoGOOGLE.
bool next(VkContext* context, Window& window, int64_t frame_period_ns, VkPresentTimeGOOGLE& when);

// Forget swapchain timing and cadence state. Call on the presentation thread when replacing the swapchain.
void reset();

}  // namespace nvn::present_grid
