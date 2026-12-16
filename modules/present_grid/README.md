# Present grid

This optional native module extracts the `GridPacer` implementation from `runtime/src/nnsdk/nvn/window.cpp` at reference commit `416d5ac` (`mhrise-recomp-source`). It uses this repository's `nvn::VkContext`, `nvn::Window`, Volk Vulkan handles, `VK_GOOGLE_display_timing` history, and Android window frame-rate hint. The live `no_present_grid` switch keeps the feature opt-out.

The native caller in `runtime/src/nnsdk/nvn/window.cpp` invokes `nvn::present_grid::next(context, window, frame_period_ns, when)` when no explicit present time was supplied. A `true` result adds one `VkPresentTimesInfoGOOGLE` record; otherwise the existing present path is used. The swapchain teardown calls `reset()` on the presentation thread. Removing this directory removes the implementation and its guarded call sites.

`grid_math.h` isolates the deterministic nearest-refresh calculation used by the pacer.

The runtime CMake source glob includes this module when present; `window.cpp` guards both calls with `__has_include`.
