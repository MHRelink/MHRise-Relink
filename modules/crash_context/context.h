#pragma once

#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <limits>
#include <sys/types.h>
#include <sys/uio.h>
#include <unistd.h>

namespace crash_context {
namespace detail {

inline size_t read_self(void* destination, uintptr_t address, size_t bytes) noexcept {
    if (!destination || !bytes || bytes - 1 > std::numeric_limits<uintptr_t>::max() - address) return 0;

    iovec local{destination, bytes};
    iovec remote{reinterpret_cast<void*>(address), bytes};
    const ssize_t copied = process_vm_readv(getpid(), &local, 1, &remote, 1, 0);
    if (copied <= 0) return 0;
    return static_cast<size_t>(copied) < bytes ? static_cast<size_t>(copied) : bytes;
}

template <typename T, size_t Count>
inline size_t read_words(T (&words)[Count], uintptr_t address) noexcept {
    return read_self(words, address, sizeof(words)) / sizeof(T);
}

template <typename T, size_t Count>
inline void print_words(FILE* out, const char* label, uintptr_t address, const T (&words)[Count], size_t copied,
                        size_t columns) noexcept {
    fprintf(out, "%s @0x%016llx (%zu/%zu words):", label, static_cast<unsigned long long>(address), copied, Count);
    if (!copied) {
        fprintf(out, " unreadable\n");
        return;
    }
    for (size_t i = 0; i < copied; ++i) {
        if (i % columns == 0) fprintf(out, "\n  ");
        if constexpr (sizeof(T) == sizeof(uint32_t))
            fprintf(out, "%08x%s", static_cast<unsigned>(words[i]), i % columns == columns - 1 ? "" : " ");
        else
            fprintf(out, "%016llx%s", static_cast<unsigned long long>(words[i]), i % columns == columns - 1 ? "" : " ");
    }
    fprintf(out, "\n");
}

}  // namespace detail

// Each kernel read is capped at 128 instruction bytes or 256 stack bytes and fails closed on bad addresses.
inline void dump(FILE* out, uint64_t pc, uint64_t lr, uint64_t sp) noexcept {
    if (!out) return;

    constexpr uintptr_t kPcBackBytes = 24 * sizeof(uint32_t);
    constexpr uint64_t kMaxAddress = std::numeric_limits<uintptr_t>::max();
    if (pc <= kMaxAddress && pc >= kPcBackBytes) {
        uint32_t words[32];
        const uintptr_t start = (static_cast<uintptr_t>(pc) - kPcBackBytes) & ~uintptr_t{3};
        const size_t copied = detail::read_words(words, start);
        detail::print_words(out, "instruction words around pc", start, words, copied, 8);
    } else {
        fprintf(out, "instruction words around pc: unreadable\n");
    }

    constexpr uintptr_t kLrBackBytes = 16 * sizeof(uint32_t);
    if (lr <= kMaxAddress && lr >= kLrBackBytes) {
        uint32_t words[16];
        const uintptr_t start = (static_cast<uintptr_t>(lr) - kLrBackBytes) & ~uintptr_t{3};
        const size_t copied = detail::read_words(words, start);
        detail::print_words(out, "instruction words before lr", start, words, copied, 8);
    } else {
        fprintf(out, "instruction words before lr: unreadable\n");
    }

    if (sp <= kMaxAddress && (sp & 7) == 0) {
        uint64_t words[32];
        const size_t copied = detail::read_words(words, static_cast<uintptr_t>(sp));
        detail::print_words(out, "stack words from sp", static_cast<uintptr_t>(sp), words, copied, 4);
    } else {
        fprintf(out, "stack words from sp: unaligned\n");
    }
}

}  // namespace crash_context
