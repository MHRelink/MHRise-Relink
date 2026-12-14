int managed_array_length(lua_State *L) {
  try {
    auto &f = frame(L);
    auto o = object(L, 1);
    auto array = f.db.find("System.Array");
    if (!array || !isa(f.db, o.type, array))
      throw std::runtime_error("Length requires a managed array");
    return array_access(L, f, o, "get_Length", 2);
  } catch (const std::exception &e) {
    lua_pushstring(L, e.what());
  }
  return lua_error(L);
}
