#include "nnsdk/nvn/vk.h"
#include "performance_hud.h"
#include "overlay_spirv.h"
#include "nnsdk/ini.h"
#include "nnsdk/nvn/nvn.h"
#include <chrono>
#include <cstring>
#include <unordered_map>

namespace nvn::performance_hud {
namespace {
struct Pipeline {
    VkDevice device = VK_NULL_HANDLE;
    VkRenderPass pass = VK_NULL_HANDLE;
    VkDescriptorSetLayout set_layout = VK_NULL_HANDLE;
    VkPipelineLayout layout = VK_NULL_HANDLE;
    VkPipeline pipeline = VK_NULL_HANDLE;
    ~Pipeline() {
        if (pipeline) vkDestroyPipeline(device, pipeline, nullptr);
        if (layout) vkDestroyPipelineLayout(device, layout, nullptr);
        if (set_layout) vkDestroyDescriptorSetLayout(device, set_layout, nullptr);
        if (pass) vkDestroyRenderPass(device, pass, nullptr);
    }
};

std::shared_ptr<Pipeline> make_pipeline(VkFormat format) {
    auto p = std::make_shared<Pipeline>();
    p->device = vk()->device;
    VkAttachmentDescription attachment{};
    attachment.format = format;
    attachment.samples = VK_SAMPLE_COUNT_1_BIT;
    attachment.loadOp = VK_ATTACHMENT_LOAD_OP_LOAD;
    attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    attachment.initialLayout = attachment.finalLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    VkAttachmentReference reference{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription subpass{};
    subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    subpass.colorAttachmentCount = 1;
    subpass.pColorAttachments = &reference;
    VkSubpassDependency dependencies[2]{};
    dependencies[0].srcSubpass = VK_SUBPASS_EXTERNAL;
    dependencies[0].dstSubpass = 0;
    dependencies[0].srcStageMask = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    dependencies[0].dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    dependencies[0].srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
    dependencies[0].dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    dependencies[1].srcSubpass = 0;
    dependencies[1].dstSubpass = VK_SUBPASS_EXTERNAL;
    dependencies[1].srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    dependencies[1].dstStageMask = VK_PIPELINE_STAGE_TRANSFER_BIT;
    dependencies[1].srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    dependencies[1].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
    VkRenderPassCreateInfo rp{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
    rp.attachmentCount = rp.subpassCount = 1;
    rp.pAttachments = &attachment;
    rp.pSubpasses = &subpass;
    rp.dependencyCount = 2;
    rp.pDependencies = dependencies;
    if (vkCreateRenderPass(p->device, &rp, nullptr, &p->pass) != VK_SUCCESS) return {};
    VkDescriptorSetLayoutBinding binding{0, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr};
    VkDescriptorSetLayoutCreateInfo descriptor{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
    descriptor.bindingCount = 1;
    descriptor.pBindings = &binding;
    if (vkCreateDescriptorSetLayout(p->device, &descriptor, nullptr, &p->set_layout) != VK_SUCCESS) return {};
    VkPushConstantRange push{VK_SHADER_STAGE_FRAGMENT_BIT, 0, 16};
    VkPipelineLayoutCreateInfo layout{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
    layout.setLayoutCount = layout.pushConstantRangeCount = 1;
    layout.pSetLayouts = &p->set_layout;
    layout.pPushConstantRanges = &push;
    if (vkCreatePipelineLayout(p->device, &layout, nullptr, &p->layout) != VK_SUCCESS) return {};
    VkShaderModule modules[2]{};
    const uint32_t* code[] = {k_overlay_vert, k_overlay_frag};
    const size_t sizes[] = {sizeof k_overlay_vert, sizeof k_overlay_frag};
    VkPipelineShaderStageCreateInfo stages[2]{};
    for (int i = 0; i < 2; ++i) {
        VkShaderModuleCreateInfo shader{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        shader.codeSize = sizes[i];
        shader.pCode = code[i];
        if (vkCreateShaderModule(p->device, &shader, nullptr, &modules[i]) != VK_SUCCESS) {
            if (modules[0]) vkDestroyShaderModule(p->device, modules[0], nullptr);
            return {};
        }
        stages[i] = {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO};
        stages[i].stage = i == 0 ? VK_SHADER_STAGE_VERTEX_BIT : VK_SHADER_STAGE_FRAGMENT_BIT;
        stages[i].module = modules[i];
        stages[i].pName = "main";
    }
    VkPipelineVertexInputStateCreateInfo input{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    VkPipelineInputAssemblyStateCreateInfo assembly{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
    assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    VkPipelineViewportStateCreateInfo viewport{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
    viewport.viewportCount = viewport.scissorCount = 1;
    VkPipelineRasterizationStateCreateInfo raster{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
    raster.polygonMode = VK_POLYGON_MODE_FILL;
    raster.lineWidth = 1.0f;
    VkPipelineMultisampleStateCreateInfo samples{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
    samples.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
    VkPipelineColorBlendAttachmentState alpha{};
    alpha.blendEnable = VK_TRUE;
    alpha.srcColorBlendFactor = VK_BLEND_FACTOR_SRC_ALPHA;
    alpha.dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    alpha.colorBlendOp = alpha.alphaBlendOp = VK_BLEND_OP_ADD;
    alpha.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
    alpha.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    alpha.colorWriteMask = 15;
    VkPipelineColorBlendStateCreateInfo blend{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
    blend.attachmentCount = 1;
    blend.pAttachments = &alpha;
    const VkDynamicState dynamic_values[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo dynamic{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
    dynamic.dynamicStateCount = 2;
    dynamic.pDynamicStates = dynamic_values;
    VkGraphicsPipelineCreateInfo info{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
    info.stageCount = 2;
    info.pStages = stages;
    info.pVertexInputState = &input;
    info.pInputAssemblyState = &assembly;
    info.pViewportState = &viewport;
    info.pRasterizationState = &raster;
    info.pMultisampleState = &samples;
    info.pColorBlendState = &blend;
    info.pDynamicState = &dynamic;
    info.layout = p->layout;
    info.renderPass = p->pass;
    const VkResult result = vkCreateGraphicsPipelines(p->device, VK_NULL_HANDLE, 1, &info, nullptr, &p->pipeline);
    for (auto module : modules) vkDestroyShaderModule(p->device, module, nullptr);
    return result == VK_SUCCESS ? p : nullptr;
}

struct Submission {
    std::shared_ptr<Pipeline> pipeline;
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    void* mapped = nullptr;
    VkDescriptorPool pool = VK_NULL_HANDLE;
    VkDescriptorSet set = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFramebuffer framebuffer = VK_NULL_HANDLE;
    VkImage image = VK_NULL_HANDLE;
    VkExtent2D extent{};
    VkDeviceSize capacity = 0;
    ~Submission() {
        const VkDevice device = pipeline->device;
        if (framebuffer) vkDestroyFramebuffer(device, framebuffer, nullptr);
        if (view) vkDestroyImageView(device, view, nullptr);
        if (pool) vkDestroyDescriptorPool(device, pool, nullptr);
        if (mapped) vkUnmapMemory(device, memory);
        if (buffer) vkDestroyBuffer(device, buffer, nullptr);
        if (memory) vkFreeMemory(device, memory, nullptr);
    }
};

std::vector<std::weak_ptr<Submission>> submissions;

std::shared_ptr<Submission> make_submission(std::shared_ptr<Pipeline> pipeline, VkImage image,
                                          VkExtent2D extent, VkFormat format, VkDeviceSize bytes) {
    auto s = std::make_shared<Submission>();
    s->pipeline = std::move(pipeline);
    s->image = image;
    s->extent = extent;
    s->capacity = bytes;
    const VkDevice device = s->pipeline->device;
    VkBufferCreateInfo buffer{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    buffer.size = bytes;
    buffer.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
    if (vkCreateBuffer(device, &buffer, nullptr, &s->buffer) != VK_SUCCESS) return {};
    VkMemoryRequirements requirements;
    vkGetBufferMemoryRequirements(device, s->buffer, &requirements);
    VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    allocation.allocationSize = requirements.size;
    allocation.memoryTypeIndex = UINT32_MAX;
    const auto& memory = vk()->memory;
    const VkMemoryPropertyFlags properties = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    for (uint32_t i = 0; i < memory.memoryTypeCount; ++i)
        if ((requirements.memoryTypeBits & (1u << i)) && (memory.memoryTypes[i].propertyFlags & properties) == properties) {
            allocation.memoryTypeIndex = i;
            break;
        }
    if (allocation.memoryTypeIndex == UINT32_MAX ||
        vkAllocateMemory(device, &allocation, nullptr, &s->memory) != VK_SUCCESS ||
        vkBindBufferMemory(device, s->buffer, s->memory, 0) != VK_SUCCESS ||
        vkMapMemory(device, s->memory, 0, VK_WHOLE_SIZE, 0, &s->mapped) != VK_SUCCESS) return {};
    VkDescriptorPoolSize size{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1};
    VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    pool.maxSets = pool.poolSizeCount = 1;
    pool.pPoolSizes = &size;
    if (vkCreateDescriptorPool(device, &pool, nullptr, &s->pool) != VK_SUCCESS) return {};
    VkDescriptorSetAllocateInfo sets{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    sets.descriptorPool = s->pool;
    sets.descriptorSetCount = 1;
    sets.pSetLayouts = &s->pipeline->set_layout;
    if (vkAllocateDescriptorSets(device, &sets, &s->set) != VK_SUCCESS) return {};
    VkDescriptorBufferInfo range{s->buffer, 0, bytes};
    VkWriteDescriptorSet write{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
    write.dstSet = s->set;
    write.descriptorCount = 1;
    write.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    write.pBufferInfo = &range;
    vkUpdateDescriptorSets(device, 1, &write, 0, nullptr);
    VkImageViewCreateInfo view{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    view.image = image;
    view.viewType = VK_IMAGE_VIEW_TYPE_2D;
    view.format = format;
    view.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    if (vkCreateImageView(device, &view, nullptr, &s->view) != VK_SUCCESS) return {};
    VkFramebufferCreateInfo framebuffer{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
    framebuffer.renderPass = s->pipeline->pass;
    framebuffer.attachmentCount = framebuffer.layers = 1;
    framebuffer.pAttachments = &s->view;
    framebuffer.width = extent.width;
    framebuffer.height = extent.height;
    if (vkCreateFramebuffer(device, &framebuffer, nullptr, &s->framebuffer) != VK_SUCCESS) return {};
    submissions.erase(std::remove_if(submissions.begin(), submissions.end(), [](const auto& weak) {
        return weak.expired();
    }), submissions.end());
    submissions.push_back(s);
    return s;
}
}  // namespace

void retire_image(VkImage image) {
    for (auto& weak : submissions) {
        if (const auto submission = weak.lock(); submission && submission->image == image) {
            // Window teardown has already idled the queue; release every view before its swapchain.
            const VkDevice device = submission->pipeline->device;
            if (submission->framebuffer) vkDestroyFramebuffer(device, submission->framebuffer, nullptr);
            if (submission->view) vkDestroyImageView(device, submission->view, nullptr);
            submission->framebuffer = VK_NULL_HANDLE;
            submission->view = VK_NULL_HANDLE;
            submission->image = VK_NULL_HANDLE;
        }
    }
}

bool record(std::shared_ptr<void>& lifetime, VkCommandBuffer cmd, VkImage image, VkExtent2D extent,
            VkFormat format, void* data, VkDeviceSize capacity, VkBufferImageCopy& region, bool stats, bool bgra) {
    static auto next_check = std::chrono::steady_clock::time_point{};
    static Settings options;
    const auto now = std::chrono::steady_clock::now();
    if (now >= next_check) {
        options = settings(nnsdk::ini::read());
        next_check = now + std::chrono::seconds(1);
    }
    if (options.position == 0 && options.size == 1 && !options.horizontal && options.opacity == 100)
        return false;  // The default keeps the existing inexpensive transfer-only overlay.
    // Real and generated frames both arrive under window.cpp's presentation mutex.
    static Image overlay;
    const int stride = region.bufferRowLength ? region.bufferRowLength : region.imageExtent.width;
    arrange(overlay, static_cast<const uint32_t*>(data), stride, region.imageExtent.width, region.imageExtent.height,
            stats, bgra, options, extent.width, extent.height);
    if (overlay.pixels.empty()) return false;
    const VkDeviceSize bytes = overlay.pixels.size() * sizeof(uint32_t);
    // Glyphs are opaque. With an opaque backdrop the arranged RGBA bytes need no blending pass.
    if (options.opacity == 100 && format == VK_FORMAT_R8G8B8A8_UNORM && bytes <= capacity) {
        std::memcpy(data, overlay.pixels.data(), size_t(bytes));
        region.bufferRowLength = region.bufferImageHeight = 0;
        region.imageOffset = {overlay.x, overlay.y, 0};
        region.imageExtent = {uint32_t(overlay.width), uint32_t(overlay.height), 1};
        return false;
    }
    static std::unordered_map<int, std::shared_ptr<Pipeline>> pipelines;
    static std::unordered_map<int, bool> unavailable;
    if (unavailable[format]) return false;
    auto& pipeline = pipelines[format];
    if (!pipeline) pipeline = make_pipeline(format);
    if (!pipeline) {
        unavailable[format] = true;
        NVN_LOG("performance HUD: alpha overlay unavailable; keeping the original counter\n");
        return false;
    }
    auto submission = std::static_pointer_cast<Submission>(lifetime);
    if (!submission || submission->pipeline != pipeline || submission->image != image || submission->capacity < bytes ||
        submission->extent.width != extent.width || submission->extent.height != extent.height) {
        submission = make_submission(pipeline, image, extent, format, bytes);
        if (!submission) return false;
        // Uploads belongs to a fenced presentation slot; replacement happens after that slot completes.
        lifetime = submission;
    }
    std::memcpy(submission->mapped, overlay.pixels.data(), size_t(bytes));
    VkRenderPassBeginInfo begin{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
    begin.renderPass = pipeline->pass;
    begin.framebuffer = submission->framebuffer;
    begin.renderArea = {{overlay.x, overlay.y}, {uint32_t(overlay.width), uint32_t(overlay.height)}};
    vkCmdBeginRenderPass(cmd, &begin, VK_SUBPASS_CONTENTS_INLINE);
    VkViewport viewport{0, 0, float(extent.width), float(extent.height), 0, 1};
    const VkRect2D scissor = begin.renderArea;
    vkCmdSetViewport(cmd, 0, 1, &viewport);
    vkCmdSetScissor(cmd, 0, 1, &scissor);
    vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline->pipeline);
    vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline->layout, 0, 1, &submission->set, 0, nullptr);
    const int push[] = {overlay.x, overlay.y, overlay.width,
            format == VK_FORMAT_R8G8B8A8_SRGB || format == VK_FORMAT_B8G8R8A8_SRGB};
    vkCmdPushConstants(cmd, pipeline->layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof push, push);
    vkCmdDraw(cmd, 3, 1, 0, 0);
    vkCmdEndRenderPass(cmd);
    return true;
}
}  // namespace nvn::performance_hud
