# Optional built-in frame generation filters

With both shader headers present, the built-in generator uses the v1.0.139 flow and warp changes: a component-wise 3x3 median on each finest flow, then a warp that rejects samples from static HUD over moving content. Extra frames for the same pair reuse the filtered flows. The base luma/downsample/patch/densify shaders are unchanged.

The GLSL and SPIR-V are from `klark231/mhrise-recomp` v1.0.139 (change `f15d15b`); the median and overlay ideas come from Bloodframe (MIT, see the root third-party notices). No shader tools are needed to build. Remove this directory and rebuild the native runtime to restore the original warp and unfiltered flows.
