#pragma once
#include <cstdlib>
#include <cstring>

namespace nvn::bindless_arrays {

inline bool automatic(bool proprietary_qualcomm, const char* device_name) {
    if (!proprietary_qualcomm || !device_name) return true;
    const char* model = std::strstr(device_name, "Adreno");
    if (!model) model = std::strstr(device_name, "adreno");
    if (!model) return true;
    while (*model && (*model < '0' || *model > '9')) ++model;
    const int number = std::atoi(model);
    return number < 700 || number >= 900;
}

inline bool enabled(bool force_on, bool force_off, bool proprietary_qualcomm, const char* device_name) {
    return !force_off && (force_on || automatic(proprietary_qualcomm, device_name));
}

}  // namespace nvn::bindless_arrays
