// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>

namespace nvn::spirv_cache::policy {

constexpr uint64_t kMinFreeBytes = 2ull << 30;
constexpr uint64_t kMaxFileBytes = 16ull << 30;
constexpr uint64_t kFreeSpaceCheckBytes = 16ull << 20;

constexpr bool within_file_limit(uint64_t file_bytes, uint64_t record_bytes) {
    return file_bytes <= kMaxFileBytes && record_bytes <= kMaxFileBytes - file_bytes;
}

constexpr bool needs_free_space_check(uint64_t bytes_since_check, uint64_t next_record_bytes) {
    return bytes_since_check >= kFreeSpaceCheckBytes ||
           next_record_bytes >= kFreeSpaceCheckBytes - bytes_since_check;
}

constexpr bool has_minimum_free_space(uint64_t available_bytes, uint64_t pending_write_bytes) {
    return pending_write_bytes <= available_bytes && available_bytes - pending_write_bytes >= kMinFreeBytes;
}

constexpr bool has_minimum_free_space(uint64_t available_bytes) {
    return has_minimum_free_space(available_bytes, 0);
}

}  // namespace nvn::spirv_cache::policy
