# Optional SGSR 1 upscaler

This module ports the single-pass Snapdragon Game Super Resolution 1 fragment shader used by the supplied upstream 1.0.139 source. Its native presenter draws directly into RGBA8/BGRA8 UNORM swapchain images that support color attachments. SGSR takes priority even with `no_fsr` set and does not need the FSR direct presenter, pipelines or working images. If SGSR is unavailable, the presenter tries FSR 1 unless disabled, then linear scaling. Picture filters run before upscaling.

Select **Settings → Upscaler → SGSR 1**, set `sgsr = 1` in `mhr.ini`, or create `<game data>/sgsr`. The choices are FSR 1 (default), Linear (`no_fsr`) and SGSR 1, in that order. With both legacy flags enabled the menu shows SGSR 1. Removing this directory restores the FSR switch and leaves the linear blit fallback in place.

`shaders/sgsr1.frag` retains Qualcomm's BSD-3-Clause notice. `spirv.h` contains the checked-in Vulkan 1.1 shaders. Regenerate it with `python modules/sgsr1/compile_shaders.py --glslc <path-to-glslc>`. The license is reproduced in `LICENSE` for source and binary distribution.
