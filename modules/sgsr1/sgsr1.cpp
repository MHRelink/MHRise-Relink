#include "sgsr1/sgsr1.h"

#include <cstdint>
#include <unordered_map>

#include "nnsdk/nvn/nvn.h"
#include "sgsr1/spirv.h"

namespace nvn::sgsr1 {
namespace {

class Presenter {
public:
    bool record(VkCommandBuffer cmd, VkImageView source, VkExtent2D input, VkExtent2D viewport, VkImage image, VkFormat format,
                VkExtent2D output, VkOffset2D offset, VkExtent2D screen) {
#if !defined(HAVE_sgsr1_present_vert_SPV) || !defined(HAVE_sgsr1_present_frag_SPV)
        (void)cmd;
        (void)source;
        (void)input;
        (void)viewport;
        (void)image;
        (void)format;
        (void)output;
        (void)offset;
        (void)screen;
        return false;
#else
        if (failed_ || !source || !image || !input.width || !input.height || !viewport.width || !viewport.height ||
            !output.width || !output.height || !screen.width || !screen.height || offset.x < 0 || offset.y < 0 ||
            viewport.width > input.width || viewport.height > input.height || output.width > INT32_MAX ||
            output.height > INT32_MAX || static_cast<int64_t>(offset.x) + output.width > screen.width ||
            static_cast<int64_t>(offset.y) + output.height > screen.height ||
            (format != VK_FORMAT_R8G8B8A8_UNORM && format != VK_FORMAT_B8G8R8A8_UNORM))
            return false;
        if (!setup(format)) return false;
        const VkFramebuffer fb = framebuffer(image, format, screen);
        if (!fb) return fail("swapchain framebuffer unavailable");

        VkClearValue black{};
        const bool skip_clear = no_clear_pass_ && offset.x == 0 && offset.y == 0 &&
                                output.width == screen.width && output.height == screen.height;
        VkRenderPassBeginInfo begin{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
        begin.renderPass = skip_clear ? no_clear_pass_ : pass_;
        begin.framebuffer = fb;
        begin.renderArea = {{0, 0}, screen};
        if (!skip_clear) {
            begin.clearValueCount = 1;
            begin.pClearValues = &black;
        }
        vkCmdBeginRenderPass(cmd, &begin, VK_SUBPASS_CONTENTS_INLINE);
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline_);
        const VkViewport vp{static_cast<float>(offset.x), static_cast<float>(offset.y), static_cast<float>(output.width),
                            static_cast<float>(output.height), 0.0f, 1.0f};
        const VkRect2D scissor{offset, output};
        vkCmdSetViewport(cmd, 0, 1, &vp);
        vkCmdSetScissor(cmd, 0, 1, &scissor);
        const VkDescriptorImageInfo info{sampler_, source, VK_IMAGE_LAYOUT_GENERAL};
        VkWriteDescriptorSet write{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        write.dstBinding = 0;
        write.descriptorCount = 1;
        write.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        write.pImageInfo = &info;
        push_(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout_, 0, 1, &write);
        struct PushConstants {
            int32_t offset[2];
            int32_t size[2];
            float texture[4];
            float scale[2];
        } constants{{offset.x, offset.y},
                    {static_cast<int32_t>(output.width), static_cast<int32_t>(output.height)},
                    {1.0f / input.width, 1.0f / input.height, static_cast<float>(input.width), static_cast<float>(input.height)},
                    {static_cast<float>(viewport.width) / input.width, static_cast<float>(viewport.height) / input.height}};
        static_assert(sizeof(PushConstants) == 40);
        vkCmdPushConstants(cmd, layout_, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof constants, &constants);
        vkCmdDraw(cmd, 3, 1, 0, 0);
        vkCmdEndRenderPass(cmd);
        return true;
#endif
    }

    void forget_swapchain() {
        VkContext* c = vk();
        if (!c || !c->device) return;
        for (auto& [image, target] : targets_) {
            vkDestroyFramebuffer(c->device, target.framebuffer, nullptr);
            vkDestroyImageView(c->device, target.view, nullptr);
        }
        targets_.clear();
    }

private:
    struct Target {
        VkImageView view = VK_NULL_HANDLE;
        VkFramebuffer framebuffer = VK_NULL_HANDLE;
        VkExtent2D extent{};
    };

    bool setup(VkFormat format) {
#if !defined(HAVE_sgsr1_present_vert_SPV) || !defined(HAVE_sgsr1_present_frag_SPV)
        (void)format;
        return false;
#else
        if (pipeline_ && format_ == format) return true;
        VkContext* c = vk();
        if (!c || !c->device) return fail("Vulkan device unavailable");
        if (pipeline_) {
            if (vkDeviceWaitIdle(c->device) != VK_SUCCESS) return fail("vkDeviceWaitIdle");
            forget_swapchain();
            vkDestroyPipeline(c->device, pipeline_, nullptr);
            if (no_clear_pass_) vkDestroyRenderPass(c->device, no_clear_pass_, nullptr);
            vkDestroyRenderPass(c->device, pass_, nullptr);
            pipeline_ = VK_NULL_HANDLE;
            pass_ = no_clear_pass_ = VK_NULL_HANDLE;
        }
        if (!c->push_descriptor) return fail("VK_KHR_push_descriptor unavailable");
        push_ = reinterpret_cast<PFN_vkCmdPushDescriptorSetKHR>(vkGetDeviceProcAddr(c->device, "vkCmdPushDescriptorSetKHR"));
        if (!push_) return fail("vkCmdPushDescriptorSetKHR unavailable");
        if (!sampler_) {
            VkSamplerCreateInfo si{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
            si.magFilter = si.minFilter = VK_FILTER_LINEAR;
            si.addressModeU = si.addressModeV = si.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            if (vkCreateSampler(c->device, &si, nullptr, &sampler_) != VK_SUCCESS) return fail("vkCreateSampler");
            const VkDescriptorSetLayoutBinding binding{0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1,
                                                        VK_SHADER_STAGE_FRAGMENT_BIT, nullptr};
            VkDescriptorSetLayoutCreateInfo dl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
            dl.flags = VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR;
            dl.bindingCount = 1;
            dl.pBindings = &binding;
            if (vkCreateDescriptorSetLayout(c->device, &dl, nullptr, &set_layout_) != VK_SUCCESS)
                return fail("vkCreateDescriptorSetLayout");
            const VkPushConstantRange pc{VK_SHADER_STAGE_FRAGMENT_BIT, 0, 40};
            VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
            pl.setLayoutCount = 1;
            pl.pSetLayouts = &set_layout_;
            pl.pushConstantRangeCount = 1;
            pl.pPushConstantRanges = &pc;
            if (vkCreatePipelineLayout(c->device, &pl, nullptr, &layout_) != VK_SUCCESS) return fail("vkCreatePipelineLayout");
        }

        VkAttachmentDescription attachment{};
        attachment.format = format;
        attachment.samples = VK_SAMPLE_COUNT_1_BIT;
        attachment.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        attachment.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        attachment.finalLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        const VkAttachmentReference color{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription subpass{};
        subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        subpass.colorAttachmentCount = 1;
        subpass.pColorAttachments = &color;
        const VkSubpassDependency dependencies[2] = {
            {VK_SUBPASS_EXTERNAL, 0, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
             VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
             VK_ACCESS_MEMORY_WRITE_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT, 0},
            {0, VK_SUBPASS_EXTERNAL, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
             VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT,
             VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT, 0}};
        VkRenderPassCreateInfo rp{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
        rp.attachmentCount = 1;
        rp.pAttachments = &attachment;
        rp.subpassCount = 1;
        rp.pSubpasses = &subpass;
        rp.dependencyCount = 2;
        rp.pDependencies = dependencies;
        VkRenderPass pass = VK_NULL_HANDLE;
        if (vkCreateRenderPass(c->device, &rp, nullptr, &pass) != VK_SUCCESS) return fail("vkCreateRenderPass");

        VkShaderModule modules[2]{};
        const uint32_t* code[2] = {k_sgsr1_present_vert_spv, k_sgsr1_present_frag_spv};
        const size_t sizes[2] = {sizeof k_sgsr1_present_vert_spv, sizeof k_sgsr1_present_frag_spv};
        for (int i = 0; i < 2; ++i) {
            VkShaderModuleCreateInfo mi{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
            mi.codeSize = sizes[i];
            mi.pCode = code[i];
            if (vkCreateShaderModule(c->device, &mi, nullptr, &modules[i]) != VK_SUCCESS) {
                for (VkShaderModule module : modules)
                    if (module) vkDestroyShaderModule(c->device, module, nullptr);
                vkDestroyRenderPass(c->device, pass, nullptr);
                return fail("vkCreateShaderModule");
            }
        }
        VkPipelineShaderStageCreateInfo stages[2] = {{VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO},
                                                      {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO}};
        stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
        stages[0].module = modules[0];
        stages[0].pName = "main";
        stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
        stages[1].module = modules[1];
        stages[1].pName = "main";
        VkPipelineVertexInputStateCreateInfo vertex{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
        VkPipelineInputAssemblyStateCreateInfo assembly{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
        assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
        VkPipelineViewportStateCreateInfo viewport{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
        viewport.viewportCount = viewport.scissorCount = 1;
        VkPipelineRasterizationStateCreateInfo raster{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
        raster.polygonMode = VK_POLYGON_MODE_FILL;
        raster.cullMode = VK_CULL_MODE_NONE;
        raster.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
        raster.lineWidth = 1.0f;
        VkPipelineMultisampleStateCreateInfo multisample{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
        multisample.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
        VkPipelineColorBlendAttachmentState blend{};
        blend.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT |
                               VK_COLOR_COMPONENT_A_BIT;
        VkPipelineColorBlendStateCreateInfo color_blend{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
        color_blend.attachmentCount = 1;
        color_blend.pAttachments = &blend;
        const VkDynamicState dynamic_states[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
        VkPipelineDynamicStateCreateInfo dynamic{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
        dynamic.dynamicStateCount = 2;
        dynamic.pDynamicStates = dynamic_states;
        VkGraphicsPipelineCreateInfo pipeline{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
        pipeline.stageCount = 2;
        pipeline.pStages = stages;
        pipeline.pVertexInputState = &vertex;
        pipeline.pInputAssemblyState = &assembly;
        pipeline.pViewportState = &viewport;
        pipeline.pRasterizationState = &raster;
        pipeline.pMultisampleState = &multisample;
        pipeline.pColorBlendState = &color_blend;
        pipeline.pDynamicState = &dynamic;
        pipeline.layout = layout_;
        pipeline.renderPass = pass;
        const VkResult result = vkCreateGraphicsPipelines(c->device, VK_NULL_HANDLE, 1, &pipeline, nullptr, &pipeline_);
        for (VkShaderModule module : modules) vkDestroyShaderModule(c->device, module, nullptr);
        if (result != VK_SUCCESS) {
            vkDestroyRenderPass(c->device, pass, nullptr);
            pipeline_ = VK_NULL_HANDLE;
            return fail("vkCreateGraphicsPipelines");
        }
        pass_ = pass;
        // Changing only loadOp keeps the pipeline and framebuffers compatible.
        attachment.loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        VkRenderPass no_clear_pass = VK_NULL_HANDLE;
        if (vkCreateRenderPass(c->device, &rp, nullptr, &no_clear_pass) == VK_SUCCESS)
            no_clear_pass_ = no_clear_pass;
        format_ = format;
        NVN_LOG("sgsr1: single-pass upscaler ready (format %d)\n", format);
        return true;
#endif
    }

    VkFramebuffer framebuffer(VkImage image, VkFormat format, VkExtent2D screen) {
        auto it = targets_.find(image);
        if (it != targets_.end()) {
            if (it->second.extent.width == screen.width && it->second.extent.height == screen.height)
                return it->second.framebuffer;
            vkDestroyFramebuffer(vk()->device, it->second.framebuffer, nullptr);
            vkDestroyImageView(vk()->device, it->second.view, nullptr);
            targets_.erase(it);
        }
        Target target;
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        vi.image = image;
        vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
        vi.format = format;
        vi.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        VkContext* c = vk();
        if (vkCreateImageView(c->device, &vi, nullptr, &target.view) != VK_SUCCESS) return VK_NULL_HANDLE;
        VkFramebufferCreateInfo fi{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
        fi.renderPass = pass_;
        fi.attachmentCount = 1;
        fi.pAttachments = &target.view;
        fi.width = screen.width;
        fi.height = screen.height;
        fi.layers = 1;
        if (vkCreateFramebuffer(c->device, &fi, nullptr, &target.framebuffer) != VK_SUCCESS) {
            vkDestroyImageView(c->device, target.view, nullptr);
            return VK_NULL_HANDLE;
        }
        target.extent = screen;
        targets_.emplace(image, target);
        return target.framebuffer;
    }

    bool fail(const char* reason) {
        NVN_LOG("sgsr1: %s, falling back to FSR if enabled, otherwise linear\n", reason);
        failed_ = true;
        return false;
    }

    bool failed_ = false;
    VkFormat format_ = VK_FORMAT_UNDEFINED;
    PFN_vkCmdPushDescriptorSetKHR push_ = nullptr;
    VkSampler sampler_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout set_layout_ = VK_NULL_HANDLE;
    VkPipelineLayout layout_ = VK_NULL_HANDLE;
    VkRenderPass pass_ = VK_NULL_HANDLE;
    VkRenderPass no_clear_pass_ = VK_NULL_HANDLE;
    VkPipeline pipeline_ = VK_NULL_HANDLE;
    std::unordered_map<VkImage, Target> targets_;
};

Presenter g_presenter;

}  // namespace

bool record(VkCommandBuffer cmd, VkImageView source, VkExtent2D input, VkExtent2D viewport, VkImage target, VkFormat format,
            VkExtent2D output, VkOffset2D offset, VkExtent2D screen) {
    return g_presenter.record(cmd, source, input, viewport, target, format, output, offset, screen);
}

void forget_swapchain() { g_presenter.forget_swapchain(); }

}  // namespace nvn::sgsr1
