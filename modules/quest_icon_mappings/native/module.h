#pragma once

#include <filesystem>
#include <cstdint>
#include <string>
#include <vector>

struct lua_State;

namespace quest_icon_mappings {
bool install(lua_State *L, const std::filesystem::path &framework);
}
