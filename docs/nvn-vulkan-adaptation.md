# MHGU NVN to Vulkan compatibility adaptation

Scope: this repository, reviewed 2026-11-28. The local MHGU reference repository is read-only. Adapt independently to Rise's ABI, shader pipeline,
version profiles and object/resource ownership. There is no MHGU backend selector in the UI.

## Core paths and changes

Paths in the Rise column are relative to runtime/src/nnsdk/nvn unless stated otherwise.

| Area | MHGU reference | Rise integration | Status in this round |
| --- | --- | --- | --- |
| Device/driver capabilities | vulkan/device.c | vk.cpp, vk.h, driver.cpp | Retains Rise's feature negotiation and optional-extension retry. Adds depth-bias-control feature checks and clears the optional path on device-creation fallback. |
| Command recording and draw/compute | cmdbuf.c, vulkan/exec.c | cmdbuf.cpp, commands.h, queue_state.h, executor.cpp | Reuses Rise's native command representation and graphics/compute execution. Does not copy MHGU guest addresses or command/object layouts. |
| Viewport/depth range/scissor | vulkan/exec.c | mhgu_display.cpp, called by Executor::draw | Adapted viewport Y inversion, depth bounds and scissor/render-area intersection. |
| Depth format capabilities | vulkan/textures.c | depth_format_compat.h, Executor::ensure_image | Adapts the requirement that depth supports both attachment writes and sampling before choosing it. Retains Rise's guest storage layout while selecting a supported floating-point substitute. |
| Depth-bias units | vulkan/device.c, vulkan/exec.c | depth_bias_compat.cpp, vk.cpp, Executor::draw | Optional FORCE_UNORM representation only for guest D24 rendered to D32. Tracks representation changes even if numeric bias is unchanged; unsupported devices use the ordinary command. |
| Samplers | vulkan/textures.c | sampler_compat.cpp, Executor::sampler | Adapts non-mipmapped clamp width and unlimited LOD convention, fixes reversed/invalid ranges, clamps bias to the queried device limit. Existing comparison, border, anisotropy and reduction behavior remains in Rise. |
| Shader translation and caching | vulkan/shaders.c, maxwell | program.cpp, spirv_cache.cpp, runtime/recompiler, runtime/eden | Reuses Rise's Maxwell/Eden to SPIR-V path and translator fingerprint. MHGU's GLSL compiler/cache is not substituted; the existing black-line fix is retained. |
| Textures, views and residency | vulkan/textures.c, tegra.c | texture.cpp, layout.cpp, texture_view.cpp, texture_region.cpp, bcn.cpp, astc.cpp, executor.cpp | Reuses Rise's layouts, mip/layer/view handling, CPU/GPU ownership and compressed-texture paths. New format capability policy is applied at the shared image-creation boundary. |
| Passes and resource lifetime | vulkan/exec.c, vulkan/textures.c | executor.cpp, resource_ref.h, gpu_memory.cpp | Retains Rise's attachment access, resource-generation handles and deferred destruction. |
| Synchronization | vulkan/exec.c | resource_access.h, executor.cpp, queue.cpp | Reuses Rise's image/memory dependencies and fence ownership. No blanket device-idle or MHGU desktop-driver-specific barriers are added. |
| Presentation and scaling | vulkan/device.c | window.cpp, present_image.cpp, present_image.h, fsr.cpp, lsfg | Reuses Rise's crop/aspect, swapchain, image semaphore/fence ownership, FSR and frame generation. Adds a narrow nnsdk_game_point runtime interface for menu input to use the same picture geometry. |
| Shadow visibility | Game-specific: not copied | shadow_control.h, game_tweaks.cpp, graphics_profile.h | On off-to-on transition, calls the game's shadow invalidator once so skipped cached shadow maps can be rebuilt. Draw skipping and comparison sampling use the same per-submit shadow flag. |

The shadow invalidator is the function called by the native dynamic-shadow setter. Both US
16.0.1 and JP 16.0.2 have the same six-instruction atomic revision increment, at different RVAs.
The runtime guards all six instructions; the real-image test also verifies the setter's branch
and the shadow-system pointer it loads. This fixes a concrete invalidation omission; without a
device run it does not establish that it is the only cause of the reported absent shadows.

## Remaining boundaries

This is not a claim of complete MHGU feature or NVN API parity. A static scan of explicit
wrapper/registration macros found 470 MHGU names and 365 Rise registrations, with 327 names
in common and 143 reference names without an explicit Rise registration. The scan includes
reference no-ops/debug/getter functions and is not proof of runtime usage or rendering support.
It identifies further work, not a reason to register fake successful stubs. In particular,
advanced blend and transform-feedback entries, DrawTexture/downsample variants, additional
getters and optional API calls still need classification against Rise's actual use.

MHGU-only HDR/FSR4 paths, game-specific render-target widening and desktop/vendor-specific
workarounds have not been adapted in this round. Rise's current scaler, frame generation and
driver behavior are retained. These gaps must be resolved or explicitly excluded before
calling the whole backend adaptation complete. Character-motion scenery flicker remains deferred.

## Validation

Host-test scripts are kept locally and are not distributed with the public repository. Checks cover:

- Java controls/gestures and Lua menu/HUD/state modules;
  Vulkan-free host assertions for viewport/scissor, coordinate mapping, LOD, format capabilities,
  bias dispatch/fallback and shadow visibility transitions.
- Actual US/JP expanded images, address guards, branch targets
  and menu/HUD/camera/player metadata. Game images are local analysis inputs, not bundled assets.
- Signed ARM64 Android build, APK signature/alignment and packaged class/native-symbol checks.
- Save-code and black-line shader checksums compared against the protected baseline.

No ADB, installation, device execution, live render validation or thermal measurement is performed.
Host tests and a successful build cannot establish visual parity, full custom-menu coverage,
real FPS, shadow appearance or HEAT improvement on the user's phone.
