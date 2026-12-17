#pragma once
#include <cstdio>
#include <cerrno>
#include <string>
#include <sys/stat.h>

namespace previous_log {
inline bool rotate(const std::string& path, const std::string& directory) {
    struct stat info{};
    if (lstat(path.c_str(), &info) != 0) return errno == ENOENT;
    if (!S_ISREG(info.st_mode)) return false;
    return !info.st_size || std::rename(path.c_str(), (directory + "/log_prev.txt").c_str()) == 0;
}
}
