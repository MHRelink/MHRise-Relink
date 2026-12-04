#pragma once
#include <cstdlib>
#include <filesystem>
#include <string>

namespace nvn::mesa_cache {

inline std::string path_utf8(const std::filesystem::path& path) {
    const auto value = path.u8string();
    return {reinterpret_cast<const char*>(value.data()), value.size()};
}

inline bool set_if_missing(const char* name, const std::string& value) {
    if (std::getenv(name)) return false;
#ifdef _WIN32
    return _putenv_s(name, value.c_str()) == 0;
#else
    return setenv(name, value.c_str(), 0) == 0;
#endif
}

inline unsigned install(const char* data, bool disabled) {
    if (disabled || !data || !*data ||
            (std::getenv("MESA_SHADER_CACHE_DIR") && std::getenv("MESA_GLSL_CACHE_DIR"))) return 0;
    const std::filesystem::path path = std::filesystem::u8path(data) / "mesa_cache";
    std::error_code error;
    std::filesystem::create_directory(path, error);
    if (error || !std::filesystem::is_directory(path, error) || error) return 0;
    const std::string directory = path_utf8(path);
    unsigned installed = set_if_missing("MESA_SHADER_CACHE_DIR", directory) ? 1u : 0u;
    if (set_if_missing("MESA_GLSL_CACHE_DIR", directory)) installed |= 2u;
    return installed;
}

}  // namespace nvn::mesa_cache
