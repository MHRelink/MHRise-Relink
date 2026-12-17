#pragma once
#include "widescreen_fov/camera_state.h"
#include "loader/optional_gameplay_lua.h"
#include "nnsdk/game_profile.h"

namespace widescreen_fov {
// A VM may have registered this fallback before the native observer took over.
inline int camera_tick(lua_State* L) {
    if (driver.load() != Driver::Fallback) return 0;
    const float aspect = camera_aspect();
    if (!valid(aspect)) return 0;
    lua_pushvalue(L, lua_upvalueindex(1)); // sdk.get_primary_camera
    lua_call(L, 0, 1);
    if (lua_isnil(L, -1)) return 0;
    const int camera = lua_gettop(L);
    lua_getfield(L, camera, "get_address");
    lua_pushvalue(L, camera);
    lua_call(L, 1, 1);
    const auto id = static_cast<uintptr_t>(luaL_checkinteger(L, -1));
    auto method = [&](const char* name) {
        lua_getfield(L, camera, "call");
        lua_pushvalue(L, camera);
        lua_pushstring(L, name);
    };
    lenses.update(id, aspect, [&] {
        method("get_FOV");
        lua_call(L, 2, 1);
        return float(lua_tonumber(L, -1));
    }, [&](bool fov, float value) {
        method(fov ? "set_FOV" : "set_AspectRatio");
        lua_pushnumber(L, value);
        lua_call(L, 3, 0);
        return true;
    });
    return 0;
}

inline bool install(lua_State* L, const uint8_t* build_id) {
    if (driver.load() != Driver::Fallback || !L || !game_profile::has_managed_mod_features(build_id) ||
        !valid(float(game_window::shape()))) return true;
    static char key;
    lua_rawgetp(L, LUA_REGISTRYINDEX, &key);
    const bool installed = lua_toboolean(L, -1);
    lua_pop(L, 1);
    if (installed) return true;
    // BeginRendering alone can be too late. Missing optional entry names differ by build.
    const bool ok = optional_gameplay_lua::load(L, "widescreen_fov", R"lua(
        local tick = ...
        local registered = false
        for _, name in ipairs({"LateUpdateBehavior", "UpdateCamera", "PrepareRendering", "BeginRendering"}) do
            if pcall(re.on_application_entry, name, tick) then registered = true end
        end
        assert(registered, "no camera update entry")
    )lua", [](lua_State* state) {
        lua_getglobal(state, "sdk");
        lua_getfield(state, -1, "get_primary_camera");
        lua_remove(state, -2);
        lua_pushcclosure(state, camera_tick, 1);
        return 1;
    });
    if (ok) {
        lua_pushboolean(L, 1);
        lua_rawsetp(L, LUA_REGISTRYINDEX, &key);
    }
    return ok;
}
} // namespace widescreen_fov
