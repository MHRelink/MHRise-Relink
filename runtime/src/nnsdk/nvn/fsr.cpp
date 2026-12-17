// FSR 1 al presentar (ver fsr.h). Todo en el hilo que presenta, con executor_mutex() tomado por quien llama.

#include "nnsdk/nvn/fsr.h"

#if defined(NVN_HAS_FSR_PRESENT_MODULE)
#include "nnsdk/nvn/fsr_present.h"
#define NVN_HAS_FSR_PRESENT 1
#endif

#if __has_include("sgsr1/sgsr1.h")
#include "sgsr1/sgsr1.h"
#define NVN_HAS_SGSR1_MODULE 1
#endif

#include <cmath>
#include <cstring>

#include "nnsdk/nvn/flags.h"
#include "nnsdk/nvn/commands.h"
#include "nnsdk/nvn/nvn.h"
#include "nnsdk/nvn/shaders/spirv.h"

namespace nvn::fsr {
namespace {

uint32_t as_uint(float f) {
    uint32_t u;
    memcpy(&u, &f, 4);
    return u;
}

uint32_t find_memory(uint32_t bits, VkMemoryPropertyFlags props) {
    const VkPhysicalDeviceMemoryProperties& m = vk()->memory;
    for (uint32_t k = 0; k < m.memoryTypeCount; k++)
        if ((bits & (1u << k)) && (m.memoryTypes[k].propertyFlags & props) == props) return k;
    return UINT32_MAX;
}

class Fsr {
public:
    void release_if_resized(VkExtent2D out) {
        if (!mid_.image || (extent_.width == out.width && extent_.height == out.height)) return;
        // Called between pictures, before either producer records. Retire the shared working
        // images only when the actual output rectangle changes.
        VkContext* c = vk();
        std::lock_guard lock(vk_queue_mutex());
        if (vkQueueWaitIdle(c->queue) != VK_SUCCESS) { fail("vkQueueWaitIdle"); return; }
        release(mid_);
        release(out_);
        extent_ = {};
    }
    bool record(VkCommandBuffer cmd, VkImageView src, VkExtent2D in, VkExtent2D viewport, VkImage dst, VkFormat format,
                VkExtent2D out, VkOffset2D at, VkExtent2D screen, bool direct_present) {
        if (!src) return false;
#if defined(NVN_HAS_SGSR1_MODULE)
        if (direct_present && NVN_FLAG("sgsr") &&
            sgsr1::record(cmd, src, in, viewport, dst, format, out, at, screen))
            return true;
#endif
        if (NVN_FLAG("no_fsr") || failed_ || !setup()) return false;
        bool direct = false;
#if defined(NVN_HAS_FSR_PRESENT)
        if (direct_present && (format == VK_FORMAT_R8G8B8A8_UNORM || format == VK_FORMAT_B8G8R8A8_UNORM))
            direct = fsr_present::prepare(dst, format, screen);
#endif
        if (!direct && format != VK_FORMAT_R8G8B8A8_UNORM) return false;
        if (!images(out, !direct)) return false;

        // Lo de antes en la cola (el frame del juego, el FSR del frame anterior que leía estas imágenes) antes que esto.
        VkMemoryBarrier mb{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        mb.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_MEMORY_READ_BIT;
        mb.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 1, &mb, 0,
                             nullptr, 0, nullptr);

        // EASU: de src (in) a mid_ (out). Las constantes, como FsrEasuCon de ffx_fsr1.h.
        // con0 va con la zona que se escala (viewport) y el resto con el tamaño de la textura, como en FsrEasuCon.
        const float iw = static_cast<float>(in.width), ih = static_cast<float>(in.height);
        const float vw = static_cast<float>(viewport.width), vh = static_cast<float>(viewport.height);
        const float ow = static_cast<float>(out.width), oh = static_cast<float>(out.height);
        const uint32_t easu[16] = {as_uint(vw / ow), as_uint(vh / oh), as_uint(0.5f * vw / ow - 0.5f), as_uint(0.5f * vh / oh - 0.5f),
                                   as_uint(1.0f / iw), as_uint(1.0f / ih), as_uint(1.0f / iw), as_uint(-1.0f / ih),
                                   as_uint(-1.0f / iw), as_uint(2.0f / ih), as_uint(1.0f / iw), as_uint(2.0f / ih),
                                   as_uint(0.0f), as_uint(4.0f / ih), 0, 0};
        dispatch(cmd, easu_, src, mid_.view, easu, sizeof easu, out);
        VkMemoryBarrier rw{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        rw.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        rw.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
        if (direct) {
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0, 1, &rw,
                                 0, nullptr, 0, nullptr);
#if defined(NVN_HAS_FSR_PRESENT)
            if (fsr_present::record(cmd, dst, screen, mid_.view, out, at, std::exp2(-0.25f))) return true;
#endif
            return false;
        }
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 1, &rw, 0,
                             nullptr, 0, nullptr);

        // RCAS: de mid_ a out_, con la nitidez en "stops" (0 = la máxima; 0,25 un poco menos, sin halos).
        const uint32_t rcas[4] = {as_uint(std::exp2(-0.25f)), 0, 0, 0};
        dispatch(cmd, rcas_, mid_.view, out_.view, rcas, sizeof rcas, out);
        rw.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 1, &rw, 0, nullptr,
                             0, nullptr);

        if (out.width != screen.width || out.height != screen.height) {
            const VkClearColorValue black{};
            const VkImageSubresourceRange range{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            vkCmdClearColorImage(cmd, dst, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &black, 1, &range);
            VkMemoryBarrier ww{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
            ww.srcAccessMask = ww.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 1, &ww, 0, nullptr,
                                 0, nullptr);
        }

        VkImageCopy region{};
        region.srcSubresource = region.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        region.extent = {out.width, out.height, 1};
        region.dstOffset = {at.x, at.y, 0};
        vkCmdCopyImage(cmd, out_.image, VK_IMAGE_LAYOUT_GENERAL, dst, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
        return true;
    }

private:
    struct Image {
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        bool pending_layout = false;
    };
    static void release(Image& img) {
        const auto device = vk()->device;
        vkDestroyImageView(device, img.view, nullptr);
        vkDestroyImage(device, img.image, nullptr);
        vkFreeMemory(device, img.memory, nullptr);
        img = {};
    }
    struct Pass {
        VkPipeline pipeline = VK_NULL_HANDLE;
    };

    bool fail(const char* why) {
        NVN_LOG("fsr: %s; se escala con el blit de siempre\n", why);
        failed_ = true;
        return false;
    }

    bool setup() {
        if (layout_) return true;
        VkContext* c = vk();
        if (!c->push_descriptor) return fail("sin VK_KHR_push_descriptor");
        push_ = reinterpret_cast<PFN_vkCmdPushDescriptorSetKHR>(vkGetDeviceProcAddr(c->device, "vkCmdPushDescriptorSetKHR"));
        if (!push_) return fail("sin vkCmdPushDescriptorSetKHR");
        VkSamplerCreateInfo si{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
        si.magFilter = si.minFilter = VK_FILTER_LINEAR;
        si.addressModeU = si.addressModeV = si.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        if (vkCreateSampler(c->device, &si, nullptr, &sampler_) != VK_SUCCESS) return fail("vkCreateSampler");
        const VkDescriptorSetLayoutBinding b[2] = {
            {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
            {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr}};
        VkDescriptorSetLayoutCreateInfo dl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        dl.flags = VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR;
        dl.bindingCount = 2;
        dl.pBindings = b;
        if (vkCreateDescriptorSetLayout(c->device, &dl, nullptr, &set_layout_) != VK_SUCCESS)
            return fail("vkCreateDescriptorSetLayout");
        const VkPushConstantRange pc{VK_SHADER_STAGE_COMPUTE_BIT, 0, 64};
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pl.setLayoutCount = 1;
        pl.pSetLayouts = &set_layout_;
        pl.pushConstantRangeCount = 1;
        pl.pPushConstantRanges = &pc;
        if (vkCreatePipelineLayout(c->device, &pl, nullptr, &layout_) != VK_SUCCESS) return fail("vkCreatePipelineLayout");
        // En FP16 si el dispositivo lo tiene (shaderFloat16 y shaderInt16, que vk.cpp enciende si están): el Adreno 650 hace
        // el doble de FP16 por ciclo y el EASU es casi todo aritmética. <datos>/fsr_fp32 (al arrancar): los de FP32.
        bool half = vk()->shader_float16 && !NVN_FLAG("fsr_fp32");
        if (half && !(pipeline(easu_, k_fsr_easu_h_spv, sizeof k_fsr_easu_h_spv) &&
                      pipeline(rcas_, k_fsr_rcas_h_spv, sizeof k_fsr_rcas_h_spv)))
            half = false;
        if (!half &&
            (!pipeline(easu_, k_fsr_easu_spv, sizeof k_fsr_easu_spv) || !pipeline(rcas_, k_fsr_rcas_spv, sizeof k_fsr_rcas_spv)))
            return fail("no se crearon sus pipelines");
        NVN_LOG("fsr: listo (EASU + RCAS, %s)\n", half ? "FP16" : "FP32");
        return true;
    }

    bool pipeline(Pass& pass, const uint32_t* code, size_t size) {
        VkContext* c = vk();
        VkShaderModuleCreateInfo mi{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        mi.codeSize = size;
        mi.pCode = code;
        VkShaderModule module;
        if (vkCreateShaderModule(c->device, &mi, nullptr, &module) != VK_SUCCESS) return false;
        VkComputePipelineCreateInfo ci{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        ci.stage = {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO};
        ci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        ci.stage.module = module;
        ci.stage.pName = "main";
        ci.layout = layout_;
        const VkResult r = vkCreateComputePipelines(c->device, VK_NULL_HANDLE, 1, &ci, nullptr, &pass.pipeline);
        vkDestroyShaderModule(c->device, module, nullptr);
        return r == VK_SUCCESS;
    }

    bool image(Image& img, VkExtent2D extent, VkImageUsageFlags usage) {
        VkContext* c = vk();
        VkImageCreateInfo ii{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ii.imageType = VK_IMAGE_TYPE_2D;
        ii.format = VK_FORMAT_R8G8B8A8_UNORM;
        ii.extent = {extent.width, extent.height, 1};
        ii.mipLevels = ii.arrayLayers = 1;
        ii.samples = VK_SAMPLE_COUNT_1_BIT;
        ii.tiling = VK_IMAGE_TILING_OPTIMAL;
        ii.usage = usage;
        ii.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vkCreateImage(c->device, &ii, nullptr, &img.image) != VK_SUCCESS) return false;
        VkMemoryRequirements req;
        vkGetImageMemoryRequirements(c->device, img.image, &req);
        VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        ai.allocationSize = req.size;
        ai.memoryTypeIndex = find_memory(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (ai.memoryTypeIndex == UINT32_MAX || vkAllocateMemory(c->device, &ai, nullptr, &img.memory) != VK_SUCCESS ||
            vkBindImageMemory(c->device, img.image, img.memory, 0) != VK_SUCCESS)
            return false;
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        vi.image = img.image;
        vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
        vi.format = VK_FORMAT_R8G8B8A8_UNORM;
        vi.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (vkCreateImageView(c->device, &vi, nullptr, &img.view) != VK_SUCCESS) return false;
        img.pending_layout = true;
        return true;
    }

    bool images(VkExtent2D out, bool need_out) {
        if (mid_.image && extent_.width == out.width && extent_.height == out.height && (!need_out || out_.image)) return true;
        if (mid_.image && (extent_.width != out.width || extent_.height != out.height)) return false;
        if ((!mid_.image && !image(mid_, out, VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT)) ||
            (need_out && !out_.image && !image(out_, out, VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT))) {
            release(mid_);
            release(out_);
            return fail("no se crearon sus imágenes");
        }
        extent_ = out;
        return true;
    }

    void dispatch(VkCommandBuffer cmd, const Pass& pass, VkImageView src, VkImageView dst, const void* constants,
                  uint32_t size, VkExtent2D out) {
        Image* target = dst == mid_.view ? &mid_ : &out_;
        if (target->pending_layout) {  // Primera escritura: de UNDEFINED a GENERAL.
            target->pending_layout = false;
            VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
            barrier.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT;
            barrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            barrier.newLayout = VK_IMAGE_LAYOUT_GENERAL;
            barrier.srcQueueFamilyIndex = barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            barrier.image = target->image;
            barrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr,
                                 0, nullptr, 1, &barrier);
        }
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pass.pipeline);
        VkDescriptorImageInfo in{sampler_, src, VK_IMAGE_LAYOUT_GENERAL}, store{VK_NULL_HANDLE, dst, VK_IMAGE_LAYOUT_GENERAL};
        VkWriteDescriptorSet w[2] = {{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET}, {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET}};
        w[0].dstBinding = 0;
        w[0].descriptorCount = 1;
        w[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        w[0].pImageInfo = &in;
        w[1].dstBinding = 1;
        w[1].descriptorCount = 1;
        w[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
        w[1].pImageInfo = &store;
        push_(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, layout_, 0, 2, w);
        vkCmdPushConstants(cmd, layout_, VK_SHADER_STAGE_COMPUTE_BIT, 0, size, constants);
        vkCmdDispatch(cmd, (out.width + 15) / 16, (out.height + 15) / 16, 1);  // 64 hilos, 16x16 píxeles cada grupo
    }

    bool failed_ = false;
    PFN_vkCmdPushDescriptorSetKHR push_ = nullptr;
    VkSampler sampler_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout set_layout_ = VK_NULL_HANDLE;
    VkPipelineLayout layout_ = VK_NULL_HANDLE;
    Pass easu_, rcas_;
    Image mid_, out_;
    VkExtent2D extent_{};
};

Fsr g_fsr;

}  // namespace

void release_if_resized(VkExtent2D output) { g_fsr.release_if_resized(output); }

bool record(VkCommandBuffer cmd, VkImageView src, VkExtent2D src_extent, VkExtent2D viewport, VkImage dst,
            VkFormat dst_format, VkExtent2D dst_extent, VkOffset2D dst_offset, VkExtent2D screen, bool direct_present) {
    return g_fsr.record(cmd, src, src_extent, viewport, dst, dst_format, dst_extent, dst_offset, screen, direct_present);
}

void forget_swapchain() {
#if defined(NVN_HAS_FSR_PRESENT)
    fsr_present::forget_swapchain();
#endif
#if defined(NVN_HAS_SGSR1_MODULE)
    sgsr1::forget_swapchain();
#endif
}

}  // namespace nvn::fsr
