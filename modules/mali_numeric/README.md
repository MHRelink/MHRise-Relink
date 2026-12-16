# Mali numeric safeguards

Optional Eden translation hook for Mali GPUs. It reduces sine/cosine input angles before shader emission and clamps fragment output components to finite FP16 range, replacing NaN with zero. Runtime overrides: `no_mali_trig`, `no_mali_finite`; the existing `precise_trig` and `finite_colors` flags can enable the same transformations on other GPUs.

The translator integration is guarded with `__has_include("mali_numeric/translate.h")`; deleting this directory removes the hook. The scalar regression test covers large-angle reduction and NaN/infinity handling without Vulkan or Android dependencies.
