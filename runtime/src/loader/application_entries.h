#pragma once

#include "loader/tdb71.h"
#include "nnsdk/game_profile.h"
#include <array>

namespace application_entries {
using Fn = void (*)(void *);
struct Entry {
  std::string_view name;
  Fn *slot;
  Fn original;
};
struct Table {
  std::array<Entry, 269> rows;
  int begin = -1, end = -1;
};

inline bool resolve(const Module &m, rise::Tdb &db, Table &table) {
  const auto *profile = game_profile::for_build_id(m.build_id);
  if (!profile || !profile->application_entries.app_pointer ||
      !profile->application_entries.pointer_dereferences) return false;
  if (m.seg_off[0] || m.seg_size[0] > m.size || uint64_t(m.seg_off[1]) + m.seg_size[1] > m.size)
    throw std::runtime_error("Invalid main segments for via.Application");
  const auto &layout = profile->application_entries;
  if (!m.base || layout.app_pointer > m.size ||
      sizeof(uintptr_t) > m.size - layout.app_pointer)
    throw std::runtime_error("Invalid via.Application pointer offset");
  uintptr_t app = *reinterpret_cast<const uintptr_t *>(m.addr(layout.app_pointer));
  for (uint8_t level = 1; level < layout.pointer_dereferences; ++level) {
    if (!app)
      return false;
    if (app % alignof(uintptr_t))
      throw std::runtime_error("Unaligned via.Application pointer");
    app = *reinterpret_cast<const uintptr_t *>(app);
  }
  if (!app)
    return false;
  if (app % alignof(uintptr_t))
    throw std::runtime_error("Unaligned via.Application pointer");
  auto ro = m.addr(m.seg_off[1]), end = ro + m.seg_size[1];
  auto type = db.find("via.ModuleEntry");
  if (!type) throw std::runtime_error("Missing via.ModuleEntry");
  auto [first, count] = db.field_range(type);
  auto &found = table.rows;
  for (size_t i = 0; i < found.size(); ++i) {
    auto row = app + 0x8e0 + 0xd0 * i;
    auto str = *reinterpret_cast<const uintptr_t *>(row);
    auto priority = *reinterpret_cast<const uint16_t *>(row + 8);
    auto slot = reinterpret_cast<Fn *>(row - 16);
    auto address = reinterpret_cast<uintptr_t>(*slot);
    if (priority + 1 >= count || str < ro || str >= end ||
        address < m.addr(0) || address >= m.addr(m.seg_size[0]) || address % 4)
      throw std::runtime_error("Invalid via.Application entry");
    auto expected = db.field(first + priority + 1, type).name;
    if (expected.size() + 1 > end - str ||
        memcmp(reinterpret_cast<const void *>(str), expected.data(),
               expected.size() + 1))
      throw std::runtime_error("via.ModuleEntry name and priority disagree");
    found[i] = {expected, slot, *slot};
  }
  int &begin = table.begin, &end_entry = table.end;
  for (size_t i = 0; i < found.size(); ++i) {
    if (found[i].name == "BeginRendering") {
      if (begin >= 0)
        throw std::runtime_error("Duplicate BeginRendering entries");
      begin = static_cast<int>(i);
    } else if (found[i].name == "EndRendering") {
      if (end_entry >= 0)
        throw std::runtime_error("Duplicate EndRendering entries");
      end_entry = static_cast<int>(i);
    }
  }
  if (begin < 0 || (layout.end_rendering && end_entry < 0))
    throw std::runtime_error("Missing game frame entries");
  auto verify_target = [&](int index, uint32_t offset, const char *name) {
    if (!offset)
      return;
    const uint64_t text_end = uint64_t{m.seg_off[0]} + m.seg_size[0];
    if (offset % 4 || offset < m.seg_off[0] ||
        uint64_t{offset} + 4 > text_end ||
        found[index].original != reinterpret_cast<Fn>(m.addr(offset)))
      throw std::runtime_error(std::string("Unexpected ") + name +
                               " entry for " + profile->id);
  };
  verify_target(begin, layout.begin_rendering, "BeginRendering");
  if (end_entry >= 0)
    verify_target(end_entry, layout.end_rendering, "EndRendering");
  return true;
}
} // namespace application_entries
