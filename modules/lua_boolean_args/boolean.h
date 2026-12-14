#pragma once
#include <lua.hpp>
#include <stdexcept>

namespace mod_lua {
inline void boolean_argument(lua_State *L, int index, bool materialize) {
  auto value = lua_tointeger(L, index);
  if (value != 0 && value != 1)
    throw std::runtime_error("Boolean argument requires true, false, 0 or 1");
  if (materialize) {
    index = lua_absindex(L, index);
    lua_pushboolean(L, value == 1);
    lua_replace(L, index);
  }
}
} // namespace mod_lua
