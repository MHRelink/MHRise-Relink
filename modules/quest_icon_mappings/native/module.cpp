#include "module.h"

#include "loader/lua_data.h"
#include "loader/optional_gameplay_lua.h"
#include "mappings.h"
#include "quest_icon_mappings_embedded.h"

#include <android/log.h>
#include <lua.hpp>

#include <cstdlib>
#include <string>

namespace quest_icon_mappings {
namespace {
char installed_key;

void push_mappings(lua_State *L, const std::vector<Mapping> &mappings) {
  lua_createtable(L, static_cast<int>(mappings.size()), 0);
  for (size_t i = 0; i < mappings.size(); ++i) {
    const auto &mapping = mappings[i];
    lua_createtable(L, 0, 3);
    lua_pushinteger(L, mapping.enemy_type);
    lua_setfield(L, -2, "EnemyType");
    lua_pushinteger(L, mapping.frame);
    lua_setfield(L, -2, "Frame");
    lua_pushinteger(L, mapping.reference_frame);
    lua_setfield(L, -2, "ReferenceFrame");
    lua_rawseti(L, -2, static_cast<lua_Integer>(i + 1));
  }
}

void mark_installed(lua_State *L) {
  lua_pushboolean(L, true);
  lua_rawsetp(L, LUA_REGISTRYINDEX, &installed_key);
}
} // namespace

bool install(lua_State *L, const std::filesystem::path &framework) {
  lua_rawgetp(L, LUA_REGISTRYINDEX, &installed_key);
  const bool installed = lua_toboolean(L, -1);
  lua_pop(L, 1);
  if (installed)
    return true;

  const char *data = std::getenv("NIER_DATA");
  auto loaded = collect(mod_lua::framework_roots(framework), data ? data : "");
  for (const auto &warning : loaded.warnings)
    mod_lua::log_message(ANDROID_LOG_WARN, warning.c_str());
  if (loaded.mappings.empty()) {
    mark_installed(L);
    return true;
  }

  const bool ok = optional_gameplay_lua::load(
      L, "quest_icon_mappings", embedded::script,
      [&loaded](lua_State *state) {
        push_mappings(state, loaded.mappings);
        return 1;
      });
  if (ok)
    mark_installed(L);
  return ok;
}
} // namespace quest_icon_mappings
