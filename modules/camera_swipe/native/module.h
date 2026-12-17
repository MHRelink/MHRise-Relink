#pragma once

#include "camera_swipe/native/transport.h"
#include <cstdint>

struct lua_State;
namespace camera_swipe {
bool install(lua_State *L, const uint8_t *build_id);
} // namespace camera_swipe
