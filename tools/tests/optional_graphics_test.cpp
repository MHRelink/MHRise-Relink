#include <cassert>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <limits>
#include <string>

#if __has_include("draw_distance/draw_distance.h")
#include "draw_distance/draw_distance.h"
static void distance_test() {
    using namespace nvn::draw_distance;
    assert(scale(false, false, false, false) == 1.0f);
    assert(scale(false, false, false, true) == .75f);
    assert(scale(false, false, true, true) == .5f);
    assert(scale(false, true, true, true) == 1.0f / 3.0f);
    assert(scale(true, true, true, true) == .25f);
    Ratio ratio;
    int first, second;
    assert(ratio.update(&first, 2, .5f) == 4);
    assert(ratio.update(&first, 4, .5f) == 4);  // Never compound our own change.
    assert(ratio.update(&first, 4, .25f) == 8);
    assert(ratio.update(&first, 8, 1) == 2);  // Switching back restores the game's value.
    assert(ratio.update(&first, 3, .5f) == 6);  // Adopt a new value written by the game.
    assert(ratio.update(&second, 8, .5f) == 16);  // A replacement renderer has its own default.
    assert(ratio.update(&second, 16, 1) == 8);
    assert(ratio.update(&second, 8, 0) == 8);
    assert(ratio.update(&second, 0, .5f) == 0);
    const float nan = std::numeric_limits<float>::quiet_NaN();
    assert(std::isnan(ratio.update(&second, nan, .5f)));
    assert(ratio.update(&second, std::numeric_limits<float>::max(), .25f)
            == std::numeric_limits<float>::max());
}
#endif

#if __has_include("bindless_arrays/bindless_arrays.h")
#include "bindless_arrays/bindless_arrays.h"
static void bindless_test() {
    using namespace nvn::bindless_arrays;
    assert(!enabled(false, false, true, "Adreno (TM) 730"));
    assert(!enabled(false, false, true, "Adreno 840"));
    assert(enabled(false, false, true, "Adreno (TM) 650"));
    assert(enabled(false, false, false, "Adreno (TM) 730"));  // Turnip keeps the normal path.
    assert(enabled(false, false, false, "Mali-G720"));
    assert(enabled(false, false, false, nullptr));
    assert(enabled(true, false, true, "Adreno (TM) 730"));
    assert(!enabled(false, true, false, "Mali-G720"));
    assert(!enabled(true, true, false, "Mali-G720"));  // Explicit off wins malformed config.
}
#endif

#if __has_include("mesa_cache/mesa_cache.h")
#include "mesa_cache/mesa_cache.h"
static void env(const char* name, const char* value) {
#ifdef _WIN32
    assert(_putenv_s(name, value ? value : "") == 0);
#else
    assert(value ? setenv(name, value, 1) == 0 : unsetenv(name) == 0);
#endif
}
static void mesa_test(const char* output) {
    namespace fs = std::filesystem;
    const char* shader = std::getenv("MESA_SHADER_CACHE_DIR");
    const bool had_shader = shader != nullptr;
    const std::string old_shader = shader ? shader : "";
    const char* glsl = std::getenv("MESA_GLSL_CACHE_DIR");
    const bool had_glsl = glsl != nullptr;
    const std::string old_glsl = glsl ? glsl : "";
    const fs::path root = fs::u8path(output) / "optional-graphics-test";
    fs::create_directories(root);
    const std::string directory = nvn::mesa_cache::path_utf8(root);
    const std::string expected = nvn::mesa_cache::path_utf8(root / "mesa_cache");
    env("MESA_SHADER_CACHE_DIR", nullptr);
    env("MESA_GLSL_CACHE_DIR", nullptr);
    assert(nvn::mesa_cache::install(directory.c_str(), true) == 0);
    assert(!std::getenv("MESA_SHADER_CACHE_DIR") && !std::getenv("MESA_GLSL_CACHE_DIR"));
    assert(nvn::mesa_cache::install(nullptr, false) == 0);
    assert(nvn::mesa_cache::install(directory.c_str(), false) == 3);
    assert(fs::is_directory(root / "mesa_cache"));
    assert(std::getenv("MESA_SHADER_CACHE_DIR") == expected);
    assert(std::getenv("MESA_GLSL_CACHE_DIR") == expected);
    assert(nvn::mesa_cache::install(directory.c_str(), false) == 0);
    env("MESA_SHADER_CACHE_DIR", "user-selected-cache");
    env("MESA_GLSL_CACHE_DIR", nullptr);
    assert(nvn::mesa_cache::install(directory.c_str(), false) == 2);
    assert(std::string(std::getenv("MESA_SHADER_CACHE_DIR")) == "user-selected-cache");
    env("MESA_SHADER_CACHE_DIR", nullptr);
    env("MESA_GLSL_CACHE_DIR", nullptr);
    const fs::path blocked = root / "blocked";
    { std::ofstream file(blocked); file << "not a directory"; }
    assert(nvn::mesa_cache::install(nvn::mesa_cache::path_utf8(blocked).c_str(), false) == 0);
    assert(!std::getenv("MESA_SHADER_CACHE_DIR") && !std::getenv("MESA_GLSL_CACHE_DIR"));
    env("MESA_SHADER_CACHE_DIR", had_shader ? old_shader.c_str() : nullptr);
    env("MESA_GLSL_CACHE_DIR", had_glsl ? old_glsl.c_str() : nullptr);
}
#endif

int main(int argc, char** argv) {
    assert(argc == 2);  // Caller supplies the D-drive test output directory.
#if __has_include("draw_distance/draw_distance.h")
    distance_test();
#endif
#if __has_include("bindless_arrays/bindless_arrays.h")
    bindless_test();
#endif
#if __has_include("mesa_cache/mesa_cache.h")
    mesa_test(argv[1]);
#endif
}
