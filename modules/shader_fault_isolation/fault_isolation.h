// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <cstdint>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unordered_set>

namespace nvn::shader_fault_isolation {

constexpr size_t kControlBytes = 0x880;
std::string variant_id(uint64_t print, uint64_t key_a, uint64_t key_b, const void* control,
                       const uint8_t* code, size_t bound, size_t (*copy)(void*, const void*, size_t));

class Quarantine {
  public:
    explicit Quarantine(const std::string& data_dir, uint64_t translator = 0, uint32_t key_version = 0);
    const std::string& translator() const { return translator_; }
    // Runtime threads only read the exact crash verdicts. The coordinator owns record and suspect state.
    bool runtime_banned(const std::string& variant) const;
    bool has_runtime_bans() const;
    bool contains(const std::string& source_id, const std::string& record_id) const;
    bool add(const std::string& source_id, const std::string& record_id, const std::string& crash_variant = {});
    bool recover_running(const std::string& status_path);
    bool suspect(const std::string& source, const std::string& record) const;
    void resolved(const std::string& source, const std::string& record);
    size_t size() const { return records_.size(); }

  private:
    static std::string key(const std::string& source_id, const std::string& record_id);
    void save_suspects() const;
    std::string path_, suspect_path_, translator_, version_;
    mutable std::mutex runtime_mutex_;
    std::unordered_set<std::string> runtime_;
    std::unordered_map<std::string, std::string> suspects_;
    std::unordered_set<std::string> records_;
};

}  // namespace nvn::shader_fault_isolation
