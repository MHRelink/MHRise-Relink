// SPDX-License-Identifier: GPL-3.0-or-later
#include "shader_fault_isolation/fault_isolation.h"

#include <fcntl.h>
#include <sys/file.h>
#include <unistd.h>
#include <algorithm>
#include <cerrno>
#include <cstdlib>
#include <cstring>

#include <cstdio>
#include <fstream>
#include <sstream>

namespace nvn::shader_fault_isolation {
namespace {
bool write_all(int fd, const char* data, size_t size) {
    while (size) {
        const ssize_t n = write(fd, data, size);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return false;
        data += n;
        size -= static_cast<size_t>(n);
    }
    return true;
}

bool valid_field(const std::string& s) {
    return !s.empty() && s.size() <= 256 && s.find_first_of(" \t\r\n=|,") == std::string::npos;
}

bool valid_variant(const std::string& s) {
    return s.size() == 48 && s.find_first_not_of("0123456789abcdef") == std::string::npos &&
           s.find_first_not_of('0', 16) != std::string::npos;
}
}  // namespace

std::string variant_id(uint64_t print, uint64_t key_a, uint64_t key_b, const void* control,
                       const uint8_t* code, size_t bound, size_t (*copy)(void*, const void*, size_t)) {
    if (!print || !(key_a | key_b) || !control || !code || !copy) return {};
    uint8_t bytes[kControlBytes];
    if (copy(bytes, control, sizeof bytes) != sizeof bytes) return {};
    uint32_t magic, begin, end, stage;
    memcpy(&magic, bytes, 4);
    memcpy(&begin, bytes + 0x700, 4);
    memcpy(&end, bytes + 0x704, 4);
    memcpy(&stage, bytes + 0x714, 4);
    if (magic != 0x98761234 || stage > 5 || !begin || (end && end < begin) ||
        std::max(begin, end) > std::min<size_t>(bound, 16u << 20)) return {};
    // The pack hashes code, constants and the entire control block. Also distinguish translation options.
    uint8_t chunk[4096];
    while (begin < end) {
        const size_t n = std::min<size_t>(end - begin, sizeof chunk);
        if (copy(chunk, code + begin, n) != n) return {};
        for (size_t i = 0; i < n; ++i) print = (print ^ chunk[i]) * 0x100000001b3ULL;
        begin += n;
    }
    for (auto b : bytes) print = (print ^ b) * 0x100000001b3ULL;
    char id[49];
    snprintf(id, sizeof id, "%016llx%016llx%016llx", (unsigned long long)print,
             (unsigned long long)key_a, (unsigned long long)key_b);
    return id;
}

std::string Quarantine::key(const std::string& source_id, const std::string& record_id) {
    return source_id + '\t' + record_id;
}

Quarantine::Quarantine(const std::string& data_dir, uint64_t translator, uint32_t key_version)
    : path_(data_dir + "/shader_warmup.quarantine"), suspect_path_(data_dir + "/shader_warmup.suspect"),
      translator_(translator || key_version ? std::to_string(translator) : ""),
      version_(translator ? "v2:" + translator_ : "v1") {
    if (key_version) {
        translator_ += ":" + std::to_string(key_version);
        version_ = "v3:" + translator_;
    }
    auto load = [&](const std::string& path, bool suspect) {
        std::ifstream in(path);
        std::string line;
        while (std::getline(in, line)) {
            if (in.eof() || line.size() > 600) continue;
            std::istringstream row(line);
            std::string tag, source, record, variant, extra;
            if (!(row >> tag >> source >> record) || tag != version_ || !valid_field(source) || !valid_field(record)) continue;
            if ((row >> variant) && (!valid_variant(variant) || row >> extra)) continue;
            if (suspect) suspects_[key(source, record)] = variant;
            else {
                records_.insert(key(source, record));
                if (!variant.empty()) runtime_.insert(variant);
            }
        }
    };
    load(path_, false);
    load(suspect_path_, true);
}

bool Quarantine::has_runtime_bans() const {
    std::lock_guard lock(runtime_mutex_);
    return !runtime_.empty();
}

bool Quarantine::runtime_banned(const std::string& variant) const {
    std::lock_guard lock(runtime_mutex_);
    return runtime_.count(variant) != 0;
}

bool Quarantine::contains(const std::string& source, const std::string& record) const {
    return records_.count(key(source, record)) != 0;
}

bool Quarantine::suspect(const std::string& source, const std::string& record) const {
    return suspects_.count(key(source, record)) != 0;
}

void Quarantine::save_suspects() const {
    const int lock = open((suspect_path_ + ".lock").c_str(), O_RDWR | O_CREAT | O_CLOEXEC | O_NOFOLLOW, 0644);
    if (lock < 0 || flock(lock, LOCK_EX) != 0) { if (lock >= 0) close(lock); return; }
    std::string temp = suspect_path_ + ".tmp.XXXXXX";
    const int fd = mkstemp(temp.data());
    bool ok = fd >= 0;
    if (ok) {
        for (const auto& [item, variant] : suspects_) {
            const std::string line = version_ + '\t' + item + (variant.empty() ? "" : "\t" + variant) + '\n';
            if (!write_all(fd, line.data(), line.size())) { ok = false; break; }
        }
        if (ok) ok = fdatasync(fd) == 0;
        if (close(fd) != 0) ok = false;
        if (ok) ok = rename(temp.c_str(), suspect_path_.c_str()) == 0;
        if (!ok) unlink(temp.c_str());
    }
    flock(lock, LOCK_UN);
    close(lock);
}

void Quarantine::resolved(const std::string& source, const std::string& record) {
    if (suspects_.erase(key(source, record))) save_suspects();
}

bool Quarantine::recover_running(const std::string& status_path) {
    std::ifstream in(status_path);
    std::string line, state, current, reason, translator, version;
    while (std::getline(in, line)) {
        if (line.size() > 4096) return false;
        const size_t split = line.find('=');
        if (split == std::string::npos) continue;
        const std::string name = line.substr(0, split), value = line.substr(split + 1);
        if (name == "version") version = value;
        else if (name == "state") state = value;
        else if (name == "current") current = value;
        else if (name == "reason") reason = value;
        else if (name == "translator") translator = value;
    }
    if (version != "1" || state != "running" || current.empty() || translator != translator_) return false;
    // Only a repeat interruption during a solo retry implicates a single shader.
    const bool solo = reason == "retry_alone" && current.find(',') == std::string::npos;
    std::istringstream flight(current);
    while (std::getline(flight, line, ',')) {
        const size_t split = line.find('|');
        if (split == std::string::npos) continue;
        const size_t last = line.find('|', split + 1);
        const std::string source = line.substr(0, split), record = line.substr(split + 1, last - split - 1);
        const std::string variant = last == std::string::npos ? "" : line.substr(last + 1);
        if (!valid_field(source) || !valid_field(record) || (last != std::string::npos && !valid_variant(variant))) continue;
        const auto item = key(source, record);
        const auto previous = suspects_.find(item);
        if (solo && previous != suspects_.end() && previous->second == variant && add(source, record, variant))
            suspects_.erase(previous);
        else if (!contains(source, record)) suspects_[item] = variant;
    }
    save_suspects();
    return true;
}

bool Quarantine::add(const std::string& source_id, const std::string& record_id, const std::string& crash_variant) {
    if (!valid_field(source_id) || !valid_field(record_id) ||
        (!crash_variant.empty() && !valid_variant(crash_variant))) return false;
    const std::string item = key(source_id, record_id);
    if (!records_.insert(item).second) return true;
    if (!crash_variant.empty()) {
        std::lock_guard lock(runtime_mutex_);
        runtime_.insert(crash_variant);
    }
    const std::string line = version_ + '\t' + item + (crash_variant.empty() ? "" : "\t" + crash_variant) + '\n';
    const int fd = open(path_.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC | O_NOFOLLOW, 0664);
    if (fd < 0) {
        records_.erase(item);
        return false;
    }
    const bool locked = flock(fd, LOCK_EX) == 0;
    const bool ok = locked && write_all(fd, line.data(), line.size()) && fdatasync(fd) == 0;
    if (locked) flock(fd, LOCK_UN);
    close(fd);
    if (!ok) records_.erase(item);
    return ok;
}

}  // namespace nvn::shader_fault_isolation
