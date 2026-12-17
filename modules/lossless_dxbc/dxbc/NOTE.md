# DXBC translator (DXVK)

From Bloodframe (`thirdparty/dxbc`, ducvd89/bloodframe at f4ac713), which vendors PancakeTAS's standalone copy of DXVK's
DXBC to SPIR-V translator (zlib licence, `LICENSE.md`). Used by `runtime/src/nnsdk/nvn/lsfg/dll.cpp` to run the
regular Lossless.dll, whose frame-generation shaders are only Direct3D bytecode.

Changed here (zlib licence): the reader and decoder bound external input, and the compiler targets SPIR-V 1.3 with
GLSL450 memory semantics for LSFG's Vulkan 1.1 device. Storage resource coherence uses decorations; barriers and
atomics use the legacy Device/Workgroup scopes and storage-class ordering.
