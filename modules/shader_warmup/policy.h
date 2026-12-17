// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <algorithm>
#include <chrono>
#include <new>
#include <string_view>

namespace nvn::shader_warmup {
constexpr std::chrono::seconds retry_delay(bool translating, unsigned failures) {
    const unsigned attempts = translating ? 3 : 5;
    return std::chrono::seconds(failures < attempts ? (translating ? 3 : 2) * failures : 0);
}

// Both recompiler entry points can turn a caught bad_alloc into an error string.
inline bool allocation_error(std::string_view error) {
    constexpr std::string_view prefix = "optimizador: ";
    if (error.starts_with(prefix)) error.remove_prefix(prefix.size());
    return error == std::bad_alloc().what();
}

constexpr bool eligible(unsigned stage, unsigned size, bool journal, bool fast, bool all) {
    return stage <= 5 && (all || !fast || (stage == 5 ? size >= 8192 : journal));
}
constexpr unsigned slots(unsigned workers, long mb, bool background, bool recovering) {
    if (mb < 1024) return 0;
    if (background || mb < 1536) return 1;
    const unsigned room = mb < 2560 ? 2 : static_cast<unsigned>((mb - 1024) / 400);
    const unsigned limit = std::min(workers, room);
    return recovering ? std::max(1u, limit / 2) : limit;
}
}  // namespace nvn::shader_warmup
