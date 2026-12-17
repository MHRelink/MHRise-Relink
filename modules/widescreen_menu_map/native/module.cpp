#include "widescreen_menu_map/native/module.h"
#include "widescreen_menu_map/native/canvas.h"
#include "loader/game_window.h"
#include "loader/optional_gameplay_lua.h"
#include "nnsdk/ini.h"
#include "widescreen_menu_map_embedded.h"

namespace widescreen_menu_map {
namespace { char screens_key, map_key; }
bool install(lua_State* L) {
    const auto canvas = canvas_for_shape(game_window::shape());
    if (!canvas || nnsdk::ini::on("widescreen_menu_map_disabled")) return true;
    const auto load = [&](const char* name, std::string_view source, const void* key) {
        lua_rawgetp(L, LUA_REGISTRYINDEX, key);
        const bool installed = lua_toboolean(L, -1);
        lua_pop(L, 1);
        if (installed) return true;
        const bool ok = optional_gameplay_lua::load(L, name, source, [&](lua_State* state) {
            lua_pushnumber(state, canvas.width);
            lua_pushnumber(state, canvas.height);
            return 2;
        });
        if (ok) {
            lua_pushboolean(L, true);
            lua_rawsetp(L, LUA_REGISTRYINDEX, key);
        }
        return ok;
    };
    // Evaluate both, even if a chunk fails; rollback is local to that chunk.
    const bool screens = load("widescreen_menu_map/screens", embedded::screens, &screens_key);
    const bool map = load("widescreen_menu_map/map", embedded::map, &map_key);
    return screens && map;
}
} // namespace widescreen_menu_map
