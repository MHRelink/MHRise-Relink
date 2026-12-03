#pragma once
#include <cstdint>

struct lua_State;

namespace rise_palamute_ride {
constexpr int NoRequest = -1;
constexpr int Expired = 11;
constexpr int ScriptError = 10;
constexpr int LuaError = 12;

void request(bool enabled);
int load(lua_State *vm);
int update(lua_State *vm, int function, bool can_ride);
}
