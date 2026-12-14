#pragma once
#include "loader/lua_data.h"
#include <cerrno>
#include <cctype>
#include <cstring>
#include <filesystem>
#include <lua.hpp>
#include <string>
#include <system_error>

namespace lua_relative_paths {
namespace fs = std::filesystem;

using mod_lua::check_relative;
using mod_lua::checked_status;

inline fs::path resolve(lua_State *L, const fs::path &root, fs::path relative, bool read) {
  check_relative(relative); // Do not normalize away a traversal across reframework/.
  relative = relative.lexically_normal();
  const auto first = *relative.begin();
  auto folder = first.string();
  for (auto &c : folder)
    c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));

  fs::path missing;
  if (folder == "reframework") {
    relative = relative.lexically_relative(first);
    missing = root / relative;
  } else {
    // Existing game files and top-level directories keep their PC layout.
    const auto game = root.has_parent_path() ? root.parent_path() : fs::path(".");
    const auto entry = checked_status(game, first);
    if (relative.has_parent_path() ? fs::is_directory(entry) : fs::exists(entry)) {
      if (relative.has_parent_path())
        checked_status(game, relative);
      return game / relative;
    }
    missing = game / relative;
    // Action Sound FX copies packs using names relative to reframework/data.
    relative = "data" / relative;
  }

  const auto local = checked_status(root, relative);
  if (!read || fs::is_regular_file(local))
    return root / relative;
  // open_data puts the private root first, followed by enabled mods in priority order.
  for (size_t i = 2; i <= lua_rawlen(L, lua_upvalueindex(3)); ++i) {
    lua_rawgeti(L, lua_upvalueindex(3), i);
    fs::path mod = lua_tostring(L, -1);
    lua_pop(L, 1);
    if (fs::is_regular_file(checked_status(mod, relative)))
      return mod / relative;
  }
  return missing;
}

inline void replace_path(lua_State *L, int index, bool read, bool create) {
  size_t size = 0;
  const char *text = lua_tolstring(L, index, &size);
  std::string name(text, size);
  if (name.find('\0') != name.npos)
    throw std::system_error(std::make_error_code(std::errc::invalid_argument));
  std::replace(name.begin(), name.end(), '\\', '/');
  if (!name.empty() && name.front() != '/') {
    const auto path = resolve(L, lua_tostring(L, lua_upvalueindex(2)), name, read);
    if (create)
      fs::create_directories(path.parent_path());
    name = path.string();
  }
  lua_pushlstring(L, name.data(), name.size());
  lua_replace(L, index);
}

// Same upvalues as the loader's original wrapper: function, private root, roots, operation.
inline int game_file(lua_State *L) {
  const auto which = lua_tointeger(L, lua_upvalueindex(4));
  int error = 0;
  try {
    if (lua_type(L, 1) == LUA_TSTRING) {
      const char *mode = which == 0 ? luaL_optstring(L, 2, "r") : "";
      const bool read = which == 1 || (which == 0 && !std::strpbrk(mode, "wa+"));
      replace_path(L, 1, read, *mode == 'w' || *mode == 'a');
    }
    if (which == 3 && lua_type(L, 2) == LUA_TSTRING)
      replace_path(L, 2, false, true);
  } catch (const std::system_error &e) {
    error = e.code().value();
  }
  if (error) {
    const char *name = which == 3 ? nullptr : lua_tostring(L, 1);
    errno = error;
    const int results = luaL_fileresult(L, 0, name);
    // io.lines raises the message instead of returning nil, message, errno.
    if (which == 1)
      return luaL_error(L, "%s", lua_tostring(L, -2));
    return results;
  }
  lua_pushvalue(L, lua_upvalueindex(1));
  lua_insert(L, 1);
  lua_call(L, lua_gettop(L) - 1, LUA_MULTRET);
  return lua_gettop(L);
}
} // namespace lua_relative_paths
