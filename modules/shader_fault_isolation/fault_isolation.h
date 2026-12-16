// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <functional>
#include <string>
#include <unordered_set>

namespace nvn::shader_fault_isolation {

class Quarantine {
  public:
    explicit Quarantine(const std::string& data_dir);
    bool contains(const std::string& source_id, const std::string& record_id) const;
    bool add(const std::string& source_id, const std::string& record_id);
    bool recover_running(const std::string& status_path,
                         const std::function<bool(const std::string&, const std::string&)>& already_done);
    size_t size() const { return records_.size(); }

  private:
    static std::string key(const std::string& source_id, const std::string& record_id);
    std::string path_;
    std::unordered_set<std::string> records_;
};

}  // namespace nvn::shader_fault_isolation
