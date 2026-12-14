void write_field_scalar(lua_State *L, int arg, ValueKind kind,
                        std::span<uint8_t> bytes) {
  // REFramework's field setter converts Lua floats to integral fields with llround.
  if (kind >= ValueKind::I8 && kind <= ValueKind::U64 &&
      lua_type(L, arg) == LUA_TNUMBER && !lua_isinteger(L, arg)) {
    arg = lua_absindex(L, arg);
    lua_pushnumber(L, std::round(lua_tonumber(L, arg)));
    lua_replace(L, arg);
  }
  write_scalar(L, arg, kind, bytes);
}
