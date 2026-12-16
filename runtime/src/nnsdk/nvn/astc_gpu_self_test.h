#pragma once

#include <array>
#include <cstdint>
#include <span>

#include "nnsdk/nvn/vk.h"

namespace nvn::astc_gpu_self_test {

struct Comparison {
    std::array<double, 4> mae{};
    uint8_t max_delta = 0;
    bool valid = false;

    bool passes() const;
};

Comparison compare_rgba(std::span<const uint8_t> expected, std::span<const uint8_t> actual);

enum class Result { Pass, Fail, Deferred };
Result run(VkContext* context, VkDescriptorSetLayout set_layout, VkPipelineLayout pipeline_layout, VkPipeline pipeline);

}  // namespace nvn::astc_gpu_self_test
