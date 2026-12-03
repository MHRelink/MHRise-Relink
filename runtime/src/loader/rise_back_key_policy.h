#pragma once

namespace rise_back_key {
inline bool pass_to_android(bool enabled, int device_id, bool gamepad_source) {
    return enabled && device_id <= 0 && !gamepad_source;
}
}
