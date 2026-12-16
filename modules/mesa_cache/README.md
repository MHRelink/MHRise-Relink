# Mesa cache paths and translator-cache recovery

This optional module creates `<NIER_DATA>/mesa_cache` before the Vulkan driver loads, then fills in only missing
`MESA_SHADER_CACHE_DIR` and `MESA_GLSL_CACHE_DIR` values. Existing environment values keep priority. Removing this
directory removes the Java setting and native helper through the project's existing optional-module discovery.

The translator cache is separate: `spirv.bin` is owned by `nvn::spirv_cache`, while this module only supplies Mesa's
driver-cache directory. No identity-rotation hook belongs in this module. The existing translator reader already:

- stores the generated translator fingerprint in the `spirv.bin` header and rebuilds the file when the fingerprint or
  format differs (`runtime/src/nnsdk/nvn/spirv_cache.cpp`);
- cuts an incomplete trailing record back to the last complete record;
- verifies each record payload on lookup and lets a failed record be translated and written again.

`runtime/recompiler/CMakeLists.txt` generates the translator fingerprint from the Eden, NVN shader bridge, sirit, and
SPIRV-Tools sources. `runtime/src/nnsdk/nvn/program.cpp` also versions translation-key semantics.

Local host checks verify that a changed fingerprint rebuilds the cache, a torn tail is truncated without losing valid
records, and a corrupt payload is rejected and can be rewritten.
