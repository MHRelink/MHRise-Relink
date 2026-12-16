// SPDX-License-Identifier: GPL-3.0-or-later
#include "shader_fault_isolation/fault_isolation.h"

#include <fcntl.h>
#include <sys/file.h>
#include <unistd.h>

#include <cstdio>
#include <fstream>

namespace nvn::shader_fault_isolation {
namespace {
bool write_all(int fd, const char* data, size_t size) {
    while (size) {
        const ssize_t n = write(fd, data, size);
        if (n <= 0) return false;
        data += n;
        size -= static_cast<size_t>(n);
    }
    return true;
}

std::string field(std::string value) {
    for (char& c : value)
        if (c == '\t' || c == '\r' || c == '\n' || c == '=') c = '_';
    return value;
}
}  // namespace

std::string Quarantine::key(const std::string& source_id, const std::string& record_id) {
    return source_id + '\t' + record_id;
}

Quarantine::Quarantine(const std::string& data_dir) : path_(data_dir + "/shader_warmup.quarantine") {
    std::ifstream in(path_);
    std::string version, source, record;
    while (in >> version >> source >> record)
        if (version == "v1" && source.size() <= 256 && record.size() <= 256) records_.insert(key(source, record));
}

bool Quarantine::contains(const std::string& source_id, const std::string& record_id) const {
    return records_.find(key(source_id, record_id)) != records_.end();
}

bool Quarantine::recover_running(
    const std::string& status_path,
    const std::function<bool(const std::string&, const std::string&)>& already_done) {
    std::ifstream in(status_path);
    std::string line, state, current;
    while (std::getline(in, line)) {
        if (line.size() > 1024) return false;
        const size_t split = line.find('=');
        if (split == std::string::npos) continue;
        const std::string name = line.substr(0, split), value = line.substr(split + 1);
        if (name == "state") state = value;
        else if (name == "current") current = value;
    }
    if (state != "running") return false;
    const size_t separator = current.find('|');
    if (separator == std::string::npos || current.find('|', separator + 1) != std::string::npos) return false;
    const std::string source = current.substr(0, separator), record = current.substr(separator + 1);
    if (source.empty() || record.empty() || source.size() > 256 || record.size() > 256) return false;
    if (already_done && already_done(source, record)) return false;
    return add(source, record);
}

bool Quarantine::add(const std::string& source_id, const std::string& record_id) {
    const std::string item = key(source_id, record_id);
    if (!records_.insert(item).second) return true;
    const int fd = open(path_.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC, 0664);
    if (fd < 0) {
        records_.erase(item);
        return false;
    }
    const bool locked = flock(fd, LOCK_EX) == 0;
    char line[600];
    const int length = snprintf(line, sizeof(line), "v1\t%s\t%s\n", field(source_id).c_str(), field(record_id).c_str());
    const bool ok = locked && length > 0 && static_cast<size_t>(length) < sizeof(line) && write_all(fd, line, length);
    if (locked) flock(fd, LOCK_UN);
    close(fd);
    if (!ok) records_.erase(item);
    return ok;
}

}  // namespace nvn::shader_fault_isolation
