#include "nnsdk/nvn/fsr_present.h"

#include <unordered_map>

#include "nnsdk/nvn/nvn.h"
#include "nnsdk/nvn/shaders/spirv.h"

namespace nvn::fsr_present {
namespace {

class Presenter {
public:
    bool prepare(VkImage image, VkFormat format, VkExtent2D screen) {
#if !defined(HAVE_fsr_present_vert_SPV) || !defined(HAVE_fsr_present_frag_SPV)
        (void)image;
        (void)format;
        (void)screen;
        return false;
#else
        if (failed_ || !image || !screen.width || !screen.height) return false;
        if (!ready(format) && !setup(format)) return false;
        auto it = targets_.find(image);
        if (it != targets_.end() && it->second.extent.width == screen.width && it->second.extent.height == screen.height)
            return true;
        if (it != targets_.end()) {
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
        if (vkCreateImageView(c->device, &vi, nullptr, &target.view) != VK_SUCCESS) return false;
        VkFramebufferCreateInfo fi{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
        fi.renderPass = pass_;
        fi.attachmentCount = 1;
        fi.pAttachments = &target.view;
        fi.width = screen.width;
        fi.height = screen.height;
        fi.layers = 1;
        if (vkCreateFramebuffer(c->device, &fi, nullptr, &target.framebuffer) != VK_SUCCESS) {
            vkDestroyImageView(c->device, target.view, nullptr);
            return false;
        }
        target.extent = screen;
        targets_.emplace(image, target);
        return true;
#endif
    }

    bool record(VkCommandBuffer cmd, VkImage image, VkExtent2D screen, VkImageView source, VkExtent2D picture,
                VkOffset2D offset, float sharpness) {
#if !defined(HAVE_fsr_present_vert_SPV) || !defined(HAVE_fsr_present_frag_SPV)
        (void)cmd;
        (void)image;
        (void)screen;
        (void)source;
        (void)picture;
        (void)offset;
        (void)sharpness;
        return false;
#else
        const auto it = targets_.find(image);
        if (it == targets_.end() || !source) return false;
        VkClearValue black{};
        VkRenderPassBeginInfo rb{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
        rb.renderPass = pass_;
        rb.framebuffer = it->second.framebuffer;
        rb.renderArea = {{0, 0}, screen};
        rb.clearValueCount = 1;
        rb.pClearValues = &black;
        vkCmdBeginRenderPass(cmd, &rb, VK_SUBPASS_CONTENTS_INLINE);
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline_);
        const VkViewport viewport{static_cast<float>(offset.x), static_cast<float>(offset.y),
                                  static_cast<float>(picture.width), static_cast<float>(picture.height), 0.0f, 1.0f};
        const VkRect2D scissor{offset, picture};
        vkCmdSetViewport(cmd, 0, 1, &viewport);
        vkCmdSetScissor(cmd, 0, 1, &scissor);
        VkDescriptorImageInfo info{sampler_, source, VK_IMAGE_LAYOUT_GENERAL};
        VkWriteDescriptorSet write{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        write.dstBinding = 0;
        write.descriptorCount = 1;
        write.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        write.pImageInfo = &info;
        push_(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout_, 0, 1, &write);
        struct PushConstants {
            int32_t x, y, width, height;
            float sharpness;
        } pc{offset.x, offset.y, static_cast<int32_t>(picture.width), static_cast<int32_t>(picture.height), sharpness};
        vkCmdPushConstants(cmd, layout_, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof pc, &pc);
        vkCmdDraw(cmd, 3, 1, 0, 0);
        vkCmdEndRenderPass(cmd);
        return true;
#endif
    }

    void forget_swapchain() {
        VkContext* c = vk();
        if (!c) return;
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

    bool ready(VkFormat format) const { return pipeline_ && format_ == format; }

    bool setup(VkFormat format) {
#if !defined(HAVE_fsr_present_vert_SPV) || !defined(HAVE_fsr_present_frag_SPV)
        (void)format;
        return false;
#else
        VkContext* c = vk();
        if (pipeline_ && format_ != format) {
            if (vkDeviceWaitIdle(c->device) != VK_SUCCESS) return fail("vkDeviceWaitIdle");
            forget_swapchain();
            vkDestroyPipeline(c->device, pipeline_, nullptr);
            vkDestroyRenderPass(c->device, pass_, nullptr);
            pipeline_ = VK_NULL_HANDLE;
            pass_ = VK_NULL_HANDLE;
        }
        if (failed_) return false;
        if (!c->push_descriptor) return fail("VK_KHR_push_descriptor unavailable");
        push_ = reinterpret_cast<PFN_vkCmdPushDescriptorSetKHR>(vkGetDeviceProcAddr(c->device, "vkCmdPushDescriptorSetKHR"));
        if (!push_) return fail("vkCmdPushDescriptorSetKHR unavailable");
        if (!sampler_) {
            VkSamplerCreateInfo si{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
            si.magFilter = si.minFilter = VK_FILTER_NEAREST;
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
            const VkPushConstantRange pc{VK_SHADER_STAGE_FRAGMENT_BIT, 0, 20};
            VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
            pl.setLayoutCount = 1;
            pl.pSetLayouts = &set_layout_;
            pl.pushConstantRangeCount = 1;
            pl.pPushConstantRanges = &pc;
            if (vkCreatePipelineLayout(c->device, &pl, nullptr, &layout_) != VK_SUCCESS)
                return fail("vkCreatePipelineLayout");
        }

        VkAttachmentDescription attachment{};
        attachment.format = format;
        attachment.samples = VK_SAMPLE_COUNT_1_BIT;
        attachment.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        attachment.initialLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        attachment.finalLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        const VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription sub{};
        sub.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        sub.colorAttachmentCount = 1;
        sub.pColorAttachments = &ref;
        const VkSubpassDependency deps[2] = {
            {VK_SUBPASS_EXTERNAL, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
             VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, 0},
            {0, VK_SUBPASS_EXTERNAL, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
             VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT, 0}};
        VkRenderPassCreateInfo rp{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
        rp.attachmentCount = 1;
        rp.pAttachments = &attachment;
        rp.subpassCount = 1;
        rp.pSubpasses = &sub;
        rp.dependencyCount = 2;
        rp.pDependencies = deps;
        if (vkCreateRenderPass(c->device, &rp, nullptr, &pass_) != VK_SUCCESS) return fail("vkCreateRenderPass");

        VkShaderModule modules[2]{};
        const uint32_t* code[2] = {k_fsr_present_vert_spv, k_fsr_present_frag_spv};
        const size_t sizes[2] = {sizeof k_fsr_present_vert_spv, sizeof k_fsr_present_frag_spv};
        for (int i = 0; i < 2; i++) {
            VkShaderModuleCreateInfo mi{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
            mi.codeSize = sizes[i];
            mi.pCode = code[i];
            if (vkCreateShaderModule(c->device, &mi, nullptr, &modules[i]) != VK_SUCCESS) {
                for (VkShaderModule module : modules)
                    if (module) vkDestroyShaderModule(c->device, module, nullptr);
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
        VkPipelineVertexInputStateCreateInfo vin{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
        VkPipelineInputAssemblyStateCreateInfo ia{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
        ia.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
        VkPipelineViewportStateCreateInfo vs{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
        vs.viewportCount = vs.scissorCount = 1;
        VkPipelineRasterizationStateCreateInfo rs{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
        rs.polygonMode = VK_POLYGON_MODE_FILL;
        rs.cullMode = VK_CULL_MODE_NONE;
        rs.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
        rs.lineWidth = 1.0f;
        VkPipelineMultisampleStateCreateInfo ms{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
        ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
        VkPipelineColorBlendAttachmentState blend{};
        blend.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT |
                               VK_COLOR_COMPONENT_A_BIT;
        VkPipelineColorBlendStateCreateInfo cb{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
        cb.attachmentCount = 1;
        cb.pAttachments = &blend;
        const VkDynamicState dynamics[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
        VkPipelineDynamicStateCreateInfo ds{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
        ds.dynamicStateCount = 2;
        ds.pDynamicStates = dynamics;
        VkGraphicsPipelineCreateInfo gi{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
        gi.stageCount = 2;
        gi.pStages = stages;
        gi.pVertexInputState = &vin;
        gi.pInputAssemblyState = &ia;
        gi.pViewportState = &vs;
        gi.pRasterizationState = &rs;
        gi.pMultisampleState = &ms;
        gi.pColorBlendState = &cb;
        gi.pDynamicState = &ds;
        gi.layout = layout_;
        gi.renderPass = pass_;
        const VkResult result = vkCreateGraphicsPipelines(c->device, VK_NULL_HANDLE, 1, &gi, nullptr, &pipeline_);
        for (VkShaderModule module : modules) vkDestroyShaderModule(c->device, module, nullptr);
        if (result != VK_SUCCESS) return fail("vkCreateGraphicsPipelines");
        format_ = format;
        NVN_LOG("fsr-present: RCAS direct-to-swapchain ready (format %d)\n", format);
        return true;
#endif
    }

    bool fail(const char* reason) {
        NVN_LOG("fsr-present: %s; keeping the copy fallback\n", reason);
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
    VkPipeline pipeline_ = VK_NULL_HANDLE;
    std::unordered_map<VkImage, Target> targets_;
};

Presenter g_presenter;

}  // namespace

bool prepare(VkImage image, VkFormat format, VkExtent2D screen) { return g_presenter.prepare(image, format, screen); }
bool record(VkCommandBuffer cmd, VkImage image, VkExtent2D screen, VkImageView source, VkExtent2D picture,
            VkOffset2D offset, float sharpness) {
    return g_presenter.record(cmd, image, screen, source, picture, offset, sharpness);
}
void forget_swapchain() { g_presenter.forget_swapchain(); }

}  // namespace nvn::fsr_present
