// Only a single verified scalar can back a byte view, including an enum's value__.
ValueKind numeric_storage(Tdb &db, uint32_t type, uint32_t width, bool write) {
  const auto base = db.find("System.ValueType"), enumeration = db.find("System.Enum");
  const bool is_enum = enumeration && db.parent(type) == enumeration;
  if (is_enum) {
    auto [first, count] = db.field_range(type);
    if (!count) throw std::runtime_error("Missing enum storage");
    auto field = db.field(first, type);
    if (field.name != "value__" || field.offset || (field.flags & (0x10 | 0x40)) ||
        (write && (field.flags & 0x20)))
      throw std::runtime_error("Invalid or read-only enum storage");
    for (size_t i = first + 1; i < first + count; ++i)
      if (!(db.field(i, type).flags & (0x10 | 0x40)))
        throw std::runtime_error("Ambiguous enum storage");
    type = field.type;
  }
  if (!base || !type || db.parent(type) != base || read<uint32_t>(db.impl(72ull * type), 8) != width)
    throw std::runtime_error("Expected a numeric managed primitive");
  if (width == 1 && type == db.find("System.SByte")) return ValueKind::I8;
  if (width == 1 && !is_enum && type == db.find("System.Boolean")) return ValueKind::Bool;
  for (const auto &entry : numeric_types) {
    if (uint32_t(entry.width) != width || !entry.matches(db, type)) continue;
    if (is_enum && (entry.view == ValueKind::F32 || entry.view == ValueKind::F64)) break;
    return value_kind(db, type);
  }
  throw std::runtime_error("Unsupported numeric storage or width");
}

int numeric_view(lua_State *L, ReadFrame &f, Object obj, uint32_t type, uint32_t width,
                 size_t relative, const NumericAccess &access, int value, auto transfer) {
  const auto kind = numeric_storage(f.db, type, width, value != 0);
  uint8_t patch[8];
  if (value) {
    // Validate signed values and unsigned masks before a partial write can run a getter.
    const bool negative = lua_tonumber(L, value) < 0;
    auto encoded = access.view;
    if (encoded == ValueKind::U8 && negative) encoded = ValueKind::I8;
    if (encoded == ValueKind::U32 && negative) encoded = ValueKind::I32;
    if (access.width == 2) encoded = negative ? ValueKind::I16 : ValueKind::U16;
    write_scalar(L, value, encoded, std::span<uint8_t>(patch, access.width));
  }
  uint8_t bytes[8]{};
  std::span<uint8_t> scalar(bytes, width);
  auto view = scalar.subspan(relative, access.width);
  if (!value || view.size() != width) {
    const int top = lua_gettop(L);
    if (transfer(0) != 1 || lua_type(L, -1) != (kind == ValueKind::Bool ? LUA_TBOOLEAN : LUA_TNUMBER))
      throw std::runtime_error("Unexpected numeric storage value");
    write_scalar(L, -1, kind, scalar);
    lua_settop(L, top);
    if (!value) {
      read_scalar(L, access.view, view);
      return 1;
    }
    // An array getter can run Lua hooks and release the handle.
    check_numeric_receiver(L, f, obj);
  }
  memcpy(view.data(), patch, view.size());
  if ((kind == ValueKind::Bool && bytes[0] > 1) ||
      (kind == ValueKind::F32 && !std::isfinite(read<float>(scalar, 0))) ||
      (kind == ValueKind::F64 && !std::isfinite(read<double>(scalar, 0))))
    throw std::runtime_error("Invalid numeric bit pattern");
  read_scalar(L, kind, scalar);
  lua_replace(L, value);
  transfer(value);
  return 0;
}
