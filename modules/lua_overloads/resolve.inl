// Reuse the argument checks without allocating managed objects while ranking candidates.
int argument_score(lua_State *L, ReadFrame &f, int index, uint32_t type, uint32_t modifier) {
  if (modifier) {
    auto *ref = static_cast<uint32_t *>(luaL_testudata(L, index, ref_mt));
    return modifier == 2 && ref && *ref == type ? 3 : -1;
  }
  const int top = lua_gettop(L);
  try {
    auto kind = value_kind(f.db, type);
    if (lua_isnil(L, index))
      return kind == ValueKind::Reference || kind == ValueKind::String ? 1 : -1;
    if (lua_type(L, index) == LUA_TSTRING && kind != ValueKind::String) return -1;
    method_argument(L, f, index, type, false);
    if (auto *o = static_cast<Object *>(luaL_testudata(L, index, object_mt)))
      return o->type == type ? 3 : isa(f.db, o->type, type) ? 2 : 1;
    if (lua_type(L, index) == LUA_TNUMBER) {
      if (kind == ValueKind::Bool) return 1;
      bool integral = kind >= ValueKind::I8 && kind <= ValueKind::U64;
      return lua_isinteger(L, index) == integral ? 3 : 2;
    }
    return 3;
  } catch (const std::runtime_error &) {
    lua_settop(L, top); // A failed boxed conversion may leave a temporary value.
    return -1;
  }
}

uint32_t resolve_call(lua_State *L, ReadFrame &f, uint32_t type, std::string_view name, int arg) {
  const int count = lua_gettop(L) - arg + 1;
  std::vector<uint32_t> candidates;
  auto method = f.db.lookup_method(type, std::string(name), count, &candidates);
  if (candidates.empty()) return method;
  int best = -1;
  for (auto id : candidates) {
    auto sig = f.db.signature_offset(id);
    int score = 0;
    for (int i = 0; i < count; ++i) {
      int fit = argument_score(L, f, arg + i, f.db.parameter_type(sig, i + 1),
                               f.db.parameter_modifier(sig, i + 1));
      if (fit < 0) {
        score = -1;
        break;
      }
      score += fit;
    }
    if (score > best) {
      method = id;
      best = score;
    }
  }
  if (!method) throw std::runtime_error("No compatible overload: " + std::string(name));
  return method;
}
