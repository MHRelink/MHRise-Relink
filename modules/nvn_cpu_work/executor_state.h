// SPDX-License-Identifier: GPL-3.0-or-later
// Draw-cache policy adapted from mhrise-recomp 1.0.139 (after Cherry Native). No owned guest objects.
#pragma once

#include <array>
#include <cstring>
#include <type_traits>

#include "nvn_cpu_work/cpu_work.h"
#include "nnsdk/ldn_net.h"
#include "nnsdk/nvn/queue_state.h"

namespace nvn::cpu_work {

// A program can be replaced at the same address; translation and count-check substitution can also
// change a stage without a new BindProgram. Never keep or dereference an old ResourceRef here.
struct StageKey {
    uintptr_t address;
    uint64_t generation, spirv;
    bool compaction;
    bool operator==(const StageKey&) const = default;
};
using Stages = std::array<StageKey, kStages>;
inline Stages stage_key(const QueueState& state) {
    Stages out{};
    for (int s = 0; s < kStages; ++s)
        if (const auto* p = state.stages[s])
            out[s] = {reinterpret_cast<uintptr_t>(p), state.stage_generation[s], p->spirv_id, p->compaction_gs};
    return out;
}

// The stamp covers bound vertex input, raster, blend, multisample and restart state. These are
// the remaining inputs, including state patched temporarily by draw() and merged render passes.
struct PsoKey {
    uint64_t stamp;
    Stages stages;
    VkRenderPass pass;
    VkPipelineLayout layout;
    std::array<VkFormat, 8> formats;
    VkFormat depth;
    uint32_t keep_masks, colors;
    VkSampleCountFlagBits samples;
    int primitive, index_type;
    uint8_t blend_enable;
    DepthStencilState ds;

    bool matches(const PsoKey& k) const {
        return stamp == k.stamp && pass == k.pass && layout == k.layout && primitive == k.primitive &&
               index_type == k.index_type && keep_masks == k.keep_masks && colors == k.colors &&
               samples == k.samples && depth == k.depth && formats == k.formats && blend_enable == k.blend_enable &&
               std::memcmp(&ds, &k.ds, sizeof ds) == 0 && stages == k.stages;
    }
};

// Cache only the buffer prefix. Image views, references, descriptor writes and dynamic binding
// remain Relink's. Only a successful match pins the direct mirror versions for this submit.
struct BufferMemo {
    struct Epoch {
        uint64_t descriptors, copies, overlays;
        bool operator==(const Epoch&) const = default;
    };
    struct Read {
        enum Kind { Staging, Mirror, Overlay, Driver, Zero } kind;
        uint64_t address, size, bytes;
        VkBuffer buffer;
        VkDeviceSize offset;
        int profile_kind;

        bool matches_driver(VkBuffer current, VkDeviceSize at, VkDeviceSize valid_bytes) const {
            return bytes <= valid_bytes && buffer == current && offset == at;
        }
        bool matches_range(const BufferRange& current) const {
            return address == current.address && size == current.size;
        }
    };
    bool valid = false;
    Epoch epoch{};
    uint64_t checked_writes = 0;
    VkPipelineLayout layout{};
    Stages stages{};
    std::vector<Read> reads;
    std::vector<VkDescriptorBufferInfo> buffers;
    std::vector<uint32_t> offsets;
    std::vector<uint64_t> contents;

    // Keep the buffer prefix in place. Dynamic draws append views and may materialize temporary buffer infos.
    void begin_draw(bool reuse, bool dynamic) {
        if (!reuse) {
            valid = false;
            reads.clear();
            buffers.clear();
            offsets.clear();
            contents.clear();
        } else if (dynamic) {
            buffers.clear();
            contents.resize(2 * offsets.size());
        }
    }

    template<class Binding, class Lookup, class Copies>
    bool matches(Epoch current, VkPipelineLayout next, const QueueState& state, Binding binding, Lookup lookup, Copies& copied) {
        if (!valid || current != epoch || layout != next || stages != stage_key(state)) return false;
        const bool recheck_copies = checked_writes != copied.invalidations();
        for (size_t i = 0; i < reads.size(); ++i) {
            const Read& read = reads[i];
            if (!binding(i, read)) return false;
            if (read.kind == Read::Mirror) {
                VkDeviceSize at = 0;
                const auto* m = lookup(read.address, read.size, &at);
                if (!m || m->buffer != read.buffer || at != read.offset) return false;
            } else if (read.kind == Read::Staging && recheck_copies) {
                const auto* copy = copied.find(read.address, read.bytes);
                if (!copy || copy->first != read.buffer || copy->second != read.offset) return false;
            }
        }
        checked_writes = copied.invalidations();
        return true;
    }
};

struct State {
    bool watch_static = false;
    bool pso = true, compute_skip = true, buffer_memo = true, mirror_memo = true, no_budget = false;
    uint64_t stamp = 0, overlay_epoch = 0;
    PsoKey key{};
    VkPipeline pipeline{};
    ComputeSets<VkPipelineLayout, VkDescriptorSet> compute;
    BufferMemo memo;
    PipelineBudget budget;

    // A draw may stop after fetching streams but before setting Vulkan input state.
    std::array<uint32_t, kMaxVertexBuffers> vertex_extent{};
    uint32_t extent_inputs = UINT32_MAX, bound_inputs = UINT32_MAX;

    template<class T> void command() {
        if constexpr (std::is_same_v<T, cmd::BindVertexAttribs>) extent_inputs = bound_inputs = UINT32_MAX;
        if constexpr (std::is_same_v<T, cmd::BindVertexStreams>) bound_inputs = UINT32_MAX;
        if constexpr (!(std::is_same_v<T, cmd::BindUniformBuffers> || std::is_same_v<T, cmd::BindStorageBuffer> ||
                        std::is_same_v<T, cmd::BindTexture> || std::is_same_v<T, cmd::BindSampler> ||
                        std::is_same_v<T, cmd::BindImage> || std::is_same_v<T, cmd::BindVertexBuffers> ||
                        std::is_same_v<T, cmd::UpdateBuffer> || std::is_same_v<T, cmd::Draw> ||
                        std::is_same_v<T, cmd::Viewport> || std::is_same_v<T, cmd::Scissor> ||
                        std::is_same_v<T, cmd::ReportValue> || std::is_same_v<T, cmd::ReportCounter> ||
                        std::is_same_v<T, cmd::FenceSync>)) ++stamp;
    }
};

}  // namespace nvn::cpu_work
