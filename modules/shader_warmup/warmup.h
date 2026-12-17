// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <string>
#include <unordered_set>

namespace nvn::shader_warmup {

struct Commands {
    bool paused = false;
    bool skip = false;
    bool background = false;
};

class Session {
  public:
    bool open(const std::string& data_dir, const std::string& source_id, size_t total);
    bool already_done(const std::string& source_id, const std::string& record_id) const;
    bool mark_done(const std::string& source_id, const std::string& record_id);
    bool clear_resume();
    void set_source_id(const std::string& source_id) { source_id_ = source_id; }
    Commands poll();
    bool holding = false;
    std::string translator;
    void publish(const char* state, const char* reason, size_t total, size_t done, size_t failed,
                 size_t quarantined, const std::string& current);
    const std::string& run_id() const { return run_id_; }

  private:
    static std::string key(const std::string& source_id, const std::string& record_id);
    bool load_resume();
    bool replace_resume(const std::string& path, bool empty);

    std::string dir_, resume_dir_, run_id_, source_id_;
    std::unordered_set<std::string> completed_;
    Commands commands_;
    long long started_ms_ = 0;
};

}  // namespace nvn::shader_warmup
