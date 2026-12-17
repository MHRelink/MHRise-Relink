#include "camera_swipe/native/module.h"

#include "camera_swipe_embedded.h"
#include "loader/optional_gameplay_lua.h"
#include "loader/rise_touch.h"
#include "nnsdk/game_profile.h"

#include <lua.hpp>

namespace camera_swipe {
namespace {
char installed_key;

int take_input(lua_State *L) {
    double dx = 0, dy = 0;
    take(dx, dy);
    lua_pushnumber(L, dx);
    lua_pushnumber(L, dy);
    return 2;
}
int set_axes(lua_State *L) {
    set_direct(static_cast<unsigned>(luaL_checkinteger(L, 1)) & 3u);
    return 0;
}
int touch_stick_state(lua_State *L) {
    float x = 0, y = 0;
    bool held = false;
    read_touch_stick(x, y, held);
    lua_pushnumber(L, x);
    lua_pushnumber(L, y);
    lua_pushboolean(L, held);
    return 3;
}
int touch_game_state(lua_State *L) {
    lua_pushinteger(L, rise_touch::state());
    return 1;
}
} // namespace

bool install(lua_State *L, const uint8_t *build_id) {
    reset();
    if (!L || !game_profile::has_managed_mod_features(build_id)) return true;
    lua_rawgetp(L, LUA_REGISTRYINDEX, &installed_key);
    const bool installed = lua_toboolean(L, -1);
    lua_pop(L, 1);
    if (installed) return true;

    const bool ok = optional_gameplay_lua::load(
        L, "camera_swipe/player_camera", camera_swipe::embedded::script,
        [](lua_State *state) {
            lua_pushcfunction(state, take_input);
            lua_pushcfunction(state, set_axes);
            lua_pushcfunction(state, touch_stick_state);
            lua_pushcfunction(state, touch_game_state);
            return 4;
        });
    if (!ok) {
        reset();
        return false;
    }
    lua_pushboolean(L, true);
    lua_rawsetp(L, LUA_REGISTRYINDEX, &installed_key);
    return true;
}
} // namespace camera_swipe
