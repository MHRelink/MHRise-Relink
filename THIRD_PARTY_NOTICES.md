# Third-party notices

This project is licensed under GPL-3.0-or-later. It uses or includes the following third-party components.

| Component | Use | License |
|---|---|---|
| [Eden](https://git.eden-emu.dev/eden-emu/eden) | Shader recompiler (`src/shader_recompiler`, `src/common`) at commit 060026dc, kept with this project's changes in `runtime/eden` (see its README and LICENSE.txt) | GPL-3.0-or-later |
| [lsfg-vk](https://github.com/PancakeTAS/lsfg-vk) (via Eden) | Frame-generation integration in `runtime/src/nnsdk/nvn/lsfg/` (loads the user's own `Lossless.dll`; no Lossless Scaling code or shaders are included) | GPL-3.0-or-later |
| [Bloodframe](https://github.com/ducvd89/bloodframe) | Motion-estimation and overlay passes adapted for use with MAKO-FG, plus the SHA-256 helper in `modules/mako_framegen/` | MIT, Copyright (c) 2025 lsfg-vk and Copyright (c) 2026 Cid |
| MAKO FG by Eugenio Segala, V1.24 | Unmodified `weights.bin` and `transport.spv` in `assets/mako/` | © 2026 Eugenio Segala, [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/); non-commercial research and educational use only |
| [AMD FidelityFX Super Resolution 1](https://github.com/GPUOpen-Effects/FidelityFX-FSR) | Upscaling shaders (`runtime/src/nnsdk/nvn/shaders/`, compiled into `spirv.h`) | MIT, Copyright (c) 2021 Advanced Micro Devices, Inc. |
| [Winlator Ludashi Plus](https://github.com/Strikebull12/winlator_ludashi_plus) | Picture filter presets adapted in `runtime/src/nnsdk/nvn/shaders/filters.comp` | MIT, Copyright (c) 2023 BrunoSX; license in `android/assets/licenses/winlator-filter.txt` |
| [SPIRV-Tools](https://github.com/KhronosGroup/SPIRV-Tools) | SPIR-V optimizer, built from the copy shipped in the Android NDK | Apache-2.0 (see `runtime/recompiler/LICENSE.SPIRV-Tools`) |
| [sirit v1.0.5](https://github.com/eden-emulator/sirit/tree/v1.0.5) | SPIR-V emitter used by the shader recompiler | Its source files carry BSD-3-Clause notices. The fork also ships [LICENSE](https://github.com/eden-emulator/sirit/blob/v1.0.5/LICENSE) and [LICENSE.txt](https://github.com/eden-emulator/sirit/blob/v1.0.5/LICENSE.txt). |
| [SPIRV-Headers](https://github.com/KhronosGroup/SPIRV-Headers) | SPIR-V grammar headers | MIT-style (Khronos) |
| [{fmt}](https://github.com/fmtlib/fmt) | Formatting library used by Eden's code | MIT |
| [Boost](https://www.boost.org/) (headers) | Used by Eden's shader recompiler | BSL-1.0 |
| Android NDK `native_app_glue` | NativeActivity glue | Apache-2.0 |
| [yun-wulian/mhrise-recomp](https://github.com/yun-wulian/mhrise-recomp) | The Lua runtime for mods, PC mod import, the Chinese menus and the NVN/Vulkan resource fixes (merged with its commit history) | GPL-3.0-or-later |
| [klark231/mhrise-recomp v1.0.138](https://github.com/klark231/mhrise-recomp/tree/af4562c68617b33df5696f84c00e455ed0bd3217) | Android Action Sound FX, voice packs, Lua paths, overloads, shared hooks and ImGui styles adapted from Klark231. Field rounding, Boolean arguments, array lengths and manual reload adapted from yun-wulian's contributions (`128dadb`, `cf8cc73`). Split into optional modules with additional validation and lifecycle changes on December 14, 2026. | GPL-3.0-or-later |
| DSH source archive (mhrise-recomp-DSH-源码.zip, supplied by the user) | Touch gestures, custom action bars and action-wheel mappings and geometry adapted into the Android controls; its left-stick edge-running implementation is not included | GPL-3.0 (the supplied archive's LICENSE) |
| [Lua](https://www.lua.org/license.html) 5.4.9 | Script runtime for mods | MIT |
| [Dear ImGui](https://github.com/ocornut/imgui) | MOD UI and HUD | MIT |
| [FreeType](https://freetype.org/license.html) 2.13.3 | Font rendering for the MOD UI | FreeType Project License (FTL) |
| [JSON for Modern C++](https://github.com/nlohmann/json) 3.11.3 | Lua mod configuration and data | MIT |
| [FFmpeg](https://ffmpeg.org/legal.html) 9.0.2 | Optional MP4 demuxer, configured by `tools/build_ffmpeg.sh` | LGPL-2.1-or-later in this configuration |
| [libarchive-android](https://github.com/zhanghai/libarchive-android) | Reading mod archives and compressed original texture headers on Android | Apache-2.0 bindings; libarchive and bundled codec notices in `android/assets/licenses/mod-archives.txt` |
| [libadrenotools](https://github.com/bylaws/libadrenotools) and liblinkernsbypass | Loading the user's own Adreno driver (`runtime/external/libadrenotools`, unmodified) | BSD-2-Clause, Copyright (c) 2021 Billy Laws (text in its `LICENSE`) |
| [klark231/mhrise-recomp v1.0.139](https://github.com/klark231/mhrise-recomp/tree/v1.0.139) | Shader preparation, NVN/Vulkan fixes, display, controls, mod support and diagnostics adapted to Relink's optional modules. See the camera swipe, quest icon mappings, widescreen menu/map and other hunters/companions module READMEs for Lua source attribution. | GPL-3.0-or-later |
| [BOTWRecompAndroid](https://github.com/mamcjr/BOTWRecompAndroid) | The approach of `astc::from_bc1` (BC1 blocks turned into ASTC blocks directly: its `runtime/nvn/bc1_astc.c`); the code here is written from the ASTC specification | MIT, Copyright (c) 2026 Peiikai |
| [Snapdragon Game Super Resolution 1](https://github.com/SnapdragonStudios/snapdragon-gsr) | The SGSR 1 upscaler (`modules/sgsr1/shaders/sgsr1.frag`, Qualcomm's `sgsr1_shader_mobile.frag` as a pass into the swapchain; compiled into `spirv.h`) | BSD-3-Clause, Copyright (c) 2025 Qualcomm Innovation Center, Inc. (text in the shader and module license) |
| [DXVK](https://github.com/doitsujin/dxvk)'s DXBC translator (PancakeTAS's standalone copy, as vendored by Bloodframe) | Direct3D shaders of the usual Lossless.dll to SPIR-V (`modules/lossless_dxbc/dxbc`; changed to write SPIR-V 1.3, see its `NOTE.md`) | zlib/libpng, Copyright (c) 2017 Philip Rebohle and others (text in its `LICENSE.md`) |
| [Arm ASTC Encoder (astcenc)](https://github.com/ARM-software/astc-encoder) 5.7.0 | Re-encoding BC textures as ASTC on GPUs without BC (`runtime/external/astcenc`, library sources only, unmodified) | Apache-2.0, Copyright 2020-2026 Arm Limited (text in its `LICENSE.txt`) |
| [volk](https://github.com/zeux/volk) | Vulkan function loader, so the driver can be the system's or the user's (`runtime/external/volk`, unmodified) | MIT, Copyright (c) 2018-2026 Arseny Kapoulkine (text in its `LICENSE.md`) |
| [ree-save-editor](https://github.com/kvasszn/ree-save-editor) | The save formats (DSSS, Citrus) that `SaveData.java` reads and writes, and the 128 Citrus curves in `android/assets/citrus_curves.bin` (the game's own constants, as that project lists them); the code here is written from the format notes and checked against real saves | GPL-3.0 |
| [MHGU-Relink](https://github.com/MEKCCK/MHGU-Relink) | NVN/Vulkan compatibility adaptations, including viewport/scissor handling; scope documented in [docs/nvn-vulkan-adaptation.md](docs/nvn-vulkan-adaptation.md) | MIT, Copyright (c) 2026 Rokk (notice below) |
| [MHGU-XX-Relink](https://github.com/MHRelink/MHGU-XX-Relink) | Reference for the v4 `HUBS4` lobby record layout in `modules/mhgu_hub/` | MIT, Copyright (c) 2026 Rokk (notice below) |

Lossless Scaling and its `Lossless.dll` are not distributed here; the DLL must come from the user's own purchase.

This project is independently maintained by the community. It has no affiliation or partnership with Capcom or the official development or publishing teams for its games. They do not sponsor or endorse this project. Rights to Monster Hunter Rise, its DLC and associated trademarks belong to their respective owners.

This repository does not contain or distribute the original game's source code, executables, ROM images, game asset packages, Switch decryption keys or player saves. Players must extract the game program (ExeFS) and assets (RomFS) from their own legitimately obtained Nintendo Switch copy.

AMD FidelityFX FSR 1 license (MIT):

```
Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.
Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:
The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.
THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
```

Bloodframe license (MIT):

```
MIT License

Copyright (c) 2025 lsfg-vk
Copyright (c) 2026 Cid

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

MAKO FG by Eugenio Segala © 2026. The optional MAKO-FG module bundles the original, unmodified V1.24 model (`weights.bin` and `transport.spv`) under [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/). The X4K1000FPS training-data condition limits all use of this model to non-commercial research and education. See `assets/mako/LICENSE` in the APK for the original terms. The upstream MAKO-FG runtime is not bundled.

MHGU-Relink and MHGU-XX-Relink licenses (MIT):

The license text below was checked at upstream commit [b3d75d41](https://github.com/MEKCCK/MHGU-Relink/blob/b3d75d41acb1aa0da95addec1e0325cc8af171b0/LICENSE) on 2026-11-28. MHGU-XX-Relink's `LICENSE` at reference commit `5dda339` has the same MIT terms and Copyright (c) 2026 Rokk. The original reference revision for the adaptations is not recorded in this repository.

```
MIT License

Copyright (c) 2026 Rokk

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
