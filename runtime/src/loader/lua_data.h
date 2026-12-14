#pragma once
#include <algorithm>
#include <filesystem>
#include <system_error>
#include <vector>
struct lua_State;
namespace mod_lua {
inline void check_relative(const std::filesystem::path &relative) {
  const auto &name = relative.native();
  if (name.find('\0') != name.npos || name.find(':') != name.npos)
    throw std::system_error(std::make_error_code(std::errc::invalid_argument));
  if (relative.empty() || relative == "." || relative.has_root_path() ||
      std::find(relative.begin(), relative.end(), "..") != relative.end())
    throw std::system_error(std::make_error_code(std::errc::permission_denied));
}

// The caller supplies a trusted base. Check it and each component, including dangling links.
inline std::filesystem::file_status checked_status(std::filesystem::path base, const std::filesystem::path &relative) {
  check_relative(relative);
  auto status = std::filesystem::symlink_status(base);
  for (const auto &part : relative) {
    if (!std::filesystem::exists(status) || std::filesystem::is_symlink(status))
      break;
    base /= part;
    status = std::filesystem::symlink_status(base);
  }
  if (std::filesystem::is_symlink(status))
    throw std::system_error(std::make_error_code(std::errc::permission_denied));
  return status;
}

std::vector<std::filesystem::path> framework_roots(const std::filesystem::path &private_root);
void open_data(lua_State *, const std::filesystem::path &);
}
