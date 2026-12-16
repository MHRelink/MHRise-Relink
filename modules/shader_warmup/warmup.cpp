// SPDX-License-Identifier: GPL-3.0-or-later
#include "shader_warmup/warmup.h"

#include <fcntl.h>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <sstream>

namespace nvn::shader_warmup {
namespace {
long long now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

bool write_all(int fd, const char* data, size_t size) {
    while (size) {
        const ssize_t n = write(fd, data, size);
        if (n <= 0) return false;
        data += n;
        size -= static_cast<size_t>(n);
    }
    return true;
}

std::string safe_field(std::string value) {
    for (char& c : value)
        if (c == '\n' || c == '\r' || c == '\t' || c == '=') c = '_';
    return value;
}
}  // namespace

std::string Session::key(const std::string& source_id, const std::string& record_id) {
    return source_id + '\t' + record_id;
}

bool Session::open(const std::string& data_dir, const std::string& source_id, size_t total) {
    (void)total;
    dir_ = data_dir;
    source_id_ = source_id;
    started_ms_ = now_ms();
    char id[96];
    snprintf(id, sizeof(id), "%d-%lld", getpid(), started_ms_);
    run_id_ = id;
    load_resume();
    return true;
}

void Session::load_resume() {
    std::ifstream in(dir_ + "/shader_warmup.resume");
    std::string version, source, record;
    while (in >> version >> source >> record)
        if (version == "v1" && source.size() <= 256 && record.size() <= 256) completed_.insert(key(source, record));
}

bool Session::already_done(const std::string& source_id, const std::string& record_id) const {
    return completed_.find(key(source_id, record_id)) != completed_.end();
}

bool Session::mark_done(const std::string& source_id, const std::string& record_id) {
    const std::string item = key(source_id, record_id);
    if (!completed_.insert(item).second) return true;
    const std::string path = dir_ + "/shader_warmup.resume";
    const int lock_fd = ::open((path + ".lock").c_str(), O_RDWR | O_CREAT | O_CLOEXEC, 0664);
    if (lock_fd < 0) {
        completed_.erase(item);
        return false;
    }
    const bool locked = flock(lock_fd, LOCK_EX) == 0;
    const int fd = locked ? ::open(path.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC, 0664) : -1;
    char line[600];
    const int length = snprintf(line, sizeof(line), "v1\t%s\t%s\n", safe_field(source_id).c_str(),
                                safe_field(record_id).c_str());
    const bool ok = fd >= 0 && length > 0 && static_cast<size_t>(length) < sizeof(line) &&
                    write_all(fd, line, length) && fdatasync(fd) == 0;
    if (fd >= 0) close(fd);
    if (locked) flock(lock_fd, LOCK_UN);
    close(lock_fd);
    if (!ok) completed_.erase(item);
    return ok;
}

bool Session::clear_resume() {
    const std::string path = dir_ + "/shader_warmup.resume";
    const int lock_fd = ::open((path + ".lock").c_str(), O_RDWR | O_CREAT | O_CLOEXEC, 0664);
    if (lock_fd < 0 || flock(lock_fd, LOCK_EX) != 0) {
        if (lock_fd >= 0) close(lock_fd);
        return false;
    }
    const std::string temp = path + ".tmp";
    const int fd = ::open(temp.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0664);
    bool ok = fd >= 0;
    if (fd >= 0) {
        ok = fdatasync(fd) == 0;
        close(fd);
    }
    if (ok) ok = rename(temp.c_str(), path.c_str()) == 0;
    flock(lock_fd, LOCK_UN);
    close(lock_fd);
    if (ok) completed_.clear();
    return ok;
}

Commands Session::poll() {
    std::ifstream in(dir_ + "/shader_warmup.control");
    std::string line, version, run, command;
    while (std::getline(in, line)) {
        const size_t split = line.find('=');
        if (split == std::string::npos) continue;
        const std::string name = line.substr(0, split), value = line.substr(split + 1);
        if (name == "version") version = value;
        else if (name == "run_id") run = value;
        else if (name == "command") command = value;
    }
    if (version == "1" && run == run_id_) {
        if (command == "pause") paused_ = true;
        else if (command == "continue") paused_ = false;
        else if (command == "skip") skipped_ = true;
    }
    return {paused_, skipped_};
}

void Session::publish(const char* state, const char* reason, size_t total, size_t done, size_t failed,
                      size_t quarantined, const std::string& current) {
    const std::string target = dir_ + "/shader_warmup.status";
    const std::string temp = target + ".tmp";
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) return;
    out << "version=1\n"
        << "run_id=" << run_id_ << '\n'
        << "state=" << safe_field(state ? state : "") << '\n'
        << "reason=" << safe_field(reason ? reason : "") << '\n'
        << "source_id=" << safe_field(source_id_) << '\n'
        << "total=" << total << '\n'
        << "done=" << done << '\n'
        << "failed=" << failed << '\n'
        << "quarantined=" << quarantined << '\n'
        << "current=" << safe_field(current) << '\n'
        << "elapsed_ms=" << (now_ms() - started_ms_) << '\n';
    out.flush();
    if (!out) return;
    out.close();
    rename(temp.c_str(), target.c_str());
}

}  // namespace nvn::shader_warmup
