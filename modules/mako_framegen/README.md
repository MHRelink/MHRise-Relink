# Optional MAKO-FG frame generation

This optional module adds MAKO-FG as a frame-generation backend. Its Java availability check and native implementation live in this directory; removing the module hides its menu choice and excludes `mako.cpp` from the existing `modules/*/*.cpp` native-source glob.

The APK contains the original V1.24 model and license in `assets/mako/`. Both settings screens and direct game launch with `fg_mako` check `<game data>/mako/` then `mako/model/` for a valid external pair. Otherwise the app prepares the bundled files in its private `files/mako-v124/` directory. Java and native code validate both SHA-256 hashes. No manual copying is needed, and game data files are never replaced.

Selecting MAKO-FG creates `<game data>/fg_mako`. `<game data>/fg_builtin` has higher priority if both flags exist. If MAKO-FG cannot initialize, the runtime falls back to the built-in generator. The shared quality flags select MAKO-FG flow scales of 25%, 50%, and 100% for Light, Balanced, and Sharp; Light uses its reduced-search performance mode.

`modules/mako_framegen/spirv.h` is checked in so ordinary builds do not need `glslc`. Run `tools/shaders.sh` with the NDK's `glslc` to regenerate it when this optional module exists. The script writes the regular runtime header as before and separately compiles this module's five shaders into its own header.

The implementation adapts Bloodframe's motion estimation and overlay passes. The upstream MIT notice is included in the root `THIRD_PARTY_NOTICES.md`, which the APK license collector already packages. MAKO FG by Eugenio Segala, © 2026. The bundled model files are unmodified. [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) and the X4K1000FPS condition restrict use to non-commercial research and education. See [original terms](assets/mako/LICENSE).
