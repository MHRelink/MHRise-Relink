#pragma once

#include <cstdint>
#include <filesystem>
#include <string>
#include <vector>

namespace quest_icon_mappings {
struct Mapping {
  int32_t enemy_type;
  int32_t frame;
  int32_t reference_frame;
};

struct LoadResult {
  std::vector<Mapping> mappings;
  std::vector<std::string> warnings;
};

LoadResult collect(std::vector<std::filesystem::path> roots,
                   const std::filesystem::path &data = {});
}
