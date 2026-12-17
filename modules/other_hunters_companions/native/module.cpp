#include "other_hunters_companions/native/module.h"
#include "loader/optional_gameplay_lua.h"
#include "nnsdk/ini.h"
#include "other_hunters_embedded.h"

namespace other_hunters_companions {
namespace {
char installed_key;
int read_mode(lua_State* L) {
    // The APK callback prioritizes hidden (2) over no_effects (1). Read one
    // snapshot every 30 game frames, retaining the existing INI/flag-file ABI.
    int mode = 0;
    try {
        const auto values = nnsdk::ini::read();
        const auto on = [&](const char* flag) {
            return nnsdk::ini::on(values, flag,
                access((nnsdk::ini::data_dir() + "/" + flag).c_str(), F_OK) == 0);
        };
        mode = mode_for(on("other_hunters_hidden"), on("other_hunters_no_effects"));
    } catch (const std::exception& e) {
        mod_lua::log_message(ANDROID_LOG_ERROR, e.what());
    }
    lua_pushinteger(L, mode);
    return 1;
}
}

bool install(lua_State* L) {
    lua_rawgetp(L, LUA_REGISTRYINDEX, &installed_key);
    const bool installed = lua_toboolean(L, -1);
    lua_pop(L, 1);
    if (installed) return true;
    const bool ok = optional_gameplay_lua::load(L, "other_hunters_companions", embedded::hunters,
        [](lua_State* state) { lua_pushcfunction(state, read_mode); return 1; });
    if (ok) {
        lua_pushboolean(L, true);
        lua_rawsetp(L, LUA_REGISTRYINDEX, &installed_key);
    }
    return ok;
}
} // namespace other_hunters_companions
