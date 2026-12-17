#include "mappings.h"

#include "loader/lua_data.h"
#include <nlohmann/json.hpp>

#include <algorithm>
#include <fstream>
#include <limits>
#include <set>
#include <system_error>

namespace quest_icon_mappings {
namespace {
namespace fs = std::filesystem;
using Json = nlohmann::json;
constexpr uintmax_t kMaxFileBytes = 1024 * 1024;
constexpr uintmax_t kMaxTotalBytes = 8 * 1024 * 1024;
constexpr size_t kMaxMappings = 65536;
constexpr size_t kMaxWarnings = 32;
constexpr auto kRelativePath = "data/quest_icon_mappings.json";

void warn(LoadResult &result, std::string message) {
  if (result.warnings.size() < kMaxWarnings) {
    result.warnings.push_back(std::move(message));
  } else if (result.warnings.size() == kMaxWarnings) {
    result.warnings.emplace_back("Further quest icon mapping warnings omitted");
  }
}

bool int32(const Json &value, int32_t &out) {
  if (!value.is_number_integer())
    return false;
  try {
    if (value.is_number_unsigned()) {
      const auto number = value.get<uint64_t>();
      if (number > static_cast<uint64_t>(std::numeric_limits<int32_t>::max()))
        return false;
      out = static_cast<int32_t>(number);
    } else {
      const auto number = value.get<int64_t>();
      if (number < std::numeric_limits<int32_t>::min() ||
          number > std::numeric_limits<int32_t>::max())
        return false;
      out = static_cast<int32_t>(number);
    }
    return true;
  } catch (const Json::exception &) {
    return false;
  }
}

void merge_file(LoadResult &result, const Json &rows,
                std::set<int32_t> &enemies, std::set<int32_t> &frames) {
  if (!rows.is_array()) {
    warn(result, "quest_icon_mappings.json must contain an array");
    return;
  }

  bool invalid_row = false;
  bool duplicate_row = false;
  for (const auto &row : rows) {
    Mapping mapping{};
    if (!row.is_object() || !row.contains("EnemyType") ||
        !row.contains("Frame") || !row.contains("ReferenceFrame") ||
        !int32(row["EnemyType"], mapping.enemy_type) ||
        !int32(row["Frame"], mapping.frame) ||
        !int32(row["ReferenceFrame"], mapping.reference_frame)) {
      invalid_row = true;
      continue;
    }
    if (enemies.contains(mapping.enemy_type) || frames.contains(mapping.frame)) {
      duplicate_row = true;
      continue;
    }
    if (result.mappings.size() == kMaxMappings) {
      warn(result, "Quest icon mapping count limit reached");
      break;
    }
    enemies.insert(mapping.enemy_type);
    frames.insert(mapping.frame);
    result.mappings.push_back(mapping);
  }
  if (invalid_row)
    warn(result, "Invalid quest icon mapping row skipped");
  if (duplicate_row)
    warn(result, "Duplicate quest enemy or icon frame skipped");
}
} // namespace

LoadResult collect(std::vector<fs::path> roots, const fs::path &data) {
  LoadResult result;
  std::set<int32_t> enemies, frames;
  uintmax_t total_bytes = 0;

  // QuestPacks follows the quest loader's pack order, after REFramework mods.
  try {
    if (!data.empty() && fs::is_directory(mod_lua::checked_status(data, "quests"))) {
      std::vector<fs::path> packs;
      for (const auto &entry : fs::directory_iterator(data / "quests")) {
        const auto name = entry.path().filename().string();
        if (!name.empty() && name.front() != '#' && name.front() != '.' &&
            fs::is_directory(entry.symlink_status()))
          packs.push_back(entry.path());
      }
      std::sort(packs.begin(), packs.end());
      roots.insert(roots.end(), packs.begin(), packs.end());
    }
  } catch (const std::system_error &) {
    warn(result, "Unsafe or unreadable quest packs directory skipped");
  }

  for (const auto &root : roots) {
    try {
      const fs::path relative{kRelativePath};
      const auto status = mod_lua::checked_status(root, relative);
      if (!fs::is_regular_file(status))
        continue;

      const auto path = root / relative;
      std::error_code ec;
      const auto size = fs::file_size(path, ec);
      if (ec) {
        warn(result, "Cannot read quest_icon_mappings.json size");
        continue;
      }
      if (size > kMaxFileBytes) {
        warn(result, "quest_icon_mappings.json exceeds the 1 MiB file limit");
        continue;
      }
      if (size > kMaxTotalBytes - total_bytes) {
        warn(result, "Quest icon mappings exceed the 8 MiB total read limit");
        break;
      }
      total_bytes += size;

      std::ifstream input(path, std::ios::binary);
      if (!input) {
        warn(result, "Cannot open quest_icon_mappings.json");
        continue;
      }
      std::string text(static_cast<size_t>(size), '\0');
      if (size && !input.read(text.data(), static_cast<std::streamsize>(size))) {
        warn(result, "Cannot read quest_icon_mappings.json");
        continue;
      }
      if (input.peek() != std::char_traits<char>::eof()) {
        warn(result, "quest_icon_mappings.json changed or exceeds its checked size");
        continue;
      }
      if (text.compare(0, 3, "\xEF\xBB\xBF") == 0)
        text.erase(0, 3);

      Json rows;
      try {
        rows = Json::parse(text);
      } catch (const Json::exception &) {
        warn(result, "Invalid JSON in quest_icon_mappings.json");
        continue;
      }
      merge_file(result, rows, enemies, frames);
      if (result.mappings.size() == kMaxMappings)
        break;
    } catch (const std::exception &) {
      warn(result, "Unsafe or unreadable quest icon mapping path skipped");
    }
  }
  return result;
}
} // namespace quest_icon_mappings
