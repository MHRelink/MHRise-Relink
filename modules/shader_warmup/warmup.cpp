// SPDX-License-Identifier: GPL-3.0-or-later
#include "shader_warmup/warmup.h"

#include <fcntl.h>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <sstream>

namespace nvn::shader_warmup {
namespace {
template <typename F>
auto retry_interrupted(F&& call) {
    auto result = call();
    while (result < 0 && errno == EINTR) result = call();
    return result;
}

long long now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

bool write_all(int fd, const char* data, size_t size) {
    while (size) {
        const ssize_t n = retry_interrupted([&] { return write(fd, data, size); });
        if (n < 0) return false;
        if (n == 0) {
            errno = EIO;
            return false;
        }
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
    const char* internal = getenv("NIER_INTERNO");
    struct stat private_dir {};
    if (internal && *internal && stat(internal, &private_dir) == 0 && S_ISDIR(private_dir.st_mode) &&
        access(internal, W_OK) == 0)
        resume_dir_ = internal;
    else
        resume_dir_ = data_dir;
    source_id_ = source_id;
    started_ms_ = now_ms();
    char id[96];
    snprintf(id, sizeof(id), "%d-%lld", getpid(), started_ms_);
    run_id_ = id;
    completed_.clear();
    commands_ = {};
    return load_resume();
}

namespace {
template <typename F>
bool locked_checkpoint(const std::string& path, F action) {
    const int fd = retry_interrupted([&] {
        return ::open((path + ".lock").c_str(), O_RDWR | O_CREAT | O_CLOEXEC | O_NOFOLLOW, 0664);
    });
    if (fd < 0) return false;
    const bool ok = retry_interrupted([&] { return flock(fd, LOCK_EX); }) == 0 && action();
    const int error = errno;
    close(fd);  // also releases flock
    if (!ok) errno = error ? error : EIO;
    return ok;
}
}  // namespace

bool Session::replace_resume(const std::string& path, bool empty) {
    std::string temp = path + ".tmp.XXXXXX";
    const int fd = mkstemp(temp.data());
    if (fd < 0) return false;
    bool ok = true;
    if (!empty) {
        for (const auto& item : completed_) {
            if (item.size() > 513 || item.find_first_of("\r\n=") != std::string::npos) continue;
            const std::string line = "v1\t" + item + "\n";
            if (!(ok = write_all(fd, line.data(), line.size()))) break;
        }
    }
    if (ok) ok = retry_interrupted([&] { return fdatasync(fd); }) == 0;
    if (close(fd) != 0) ok = false;
    if (ok && rename(temp.c_str(), path.c_str()) == 0) return true;
    const int error = errno;
    unlink(temp.c_str());
    errno = error;
    return false;
}

bool Session::load_resume() {
    const std::string path = resume_dir_ + "/shader_warmup.resume";
    return locked_checkpoint(path, [&] {
        // Even an empty private file is authoritative after a cache clear.
        int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        const bool migrate = fd < 0 && errno == ENOENT && resume_dir_ != dir_;
        if (migrate) fd = ::open((dir_ + "/shader_warmup.resume").c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        if (fd < 0) return errno == ENOENT;
        struct stat st {};
        if (fstat(fd, &st) != 0 || !S_ISREG(st.st_mode) || st.st_size < 0 || st.st_size > (64 << 20)) {
            close(fd);
            errno = EINVAL;
            return false;
        }
        FILE* in = fdopen(fd, "r");
        if (!in) { close(fd); return false; }
        char line[600];
        while (fgets(line, sizeof line, in)) {
            if (!strchr(line, '\n')) {
                int c;
                while ((c = fgetc(in)) != EOF && c != '\n') {}
                continue;
            }
            std::istringstream row(line);
            std::string version, source, record, extra;
            if (row >> version >> source >> record && version == "v1" && !(row >> extra) &&
                source.size() <= 256 && record.size() <= 256) {
                completed_.insert(key(source, record));
                if (completed_.size() > 600000) { fclose(in); errno = EFBIG; return false; }
            }
        }
        const bool ok = !ferror(in);
        fclose(in);
        if (!ok) { errno = EIO; return false; }
        return !migrate || replace_resume(path, false);
    });
}

bool Session::already_done(const std::string& source_id, const std::string& record_id) const {
    return completed_.find(key(source_id, record_id)) != completed_.end();
}

bool Session::mark_done(const std::string& source_id, const std::string& record_id) {
    const std::string item = key(source_id, record_id);
    if (!completed_.insert(item).second) return true;
    const std::string path = resume_dir_ + "/shader_warmup.resume";
    const bool ok = locked_checkpoint(path, [&] {
        const int fd = retry_interrupted([&] {
            return ::open(path.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC | O_NOFOLLOW, 0664);
        });
        if (fd < 0) return false;
        const std::string line = "v1\t" + safe_field(source_id) + '\t' + safe_field(record_id) + '\n';
        const bool saved = write_all(fd, line.data(), line.size()) && retry_interrupted([&] { return fdatasync(fd); }) == 0;
        return close(fd) == 0 && saved;
    });
    if (!ok) completed_.erase(item);
    return ok;
}

bool Session::clear_resume() {
    const std::string path = resume_dir_ + "/shader_warmup.resume";
    if (!locked_checkpoint(path, [&] { return replace_resume(path, true); })) return false;
    completed_.clear();
    return true;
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
        if (command == "pause") commands_.paused = true;
        else if (command == "continue") commands_.paused = false;
        else if (command == "background") { commands_.background = true; commands_.paused = false; }
        else if (command == "skip") commands_.skip = true;
    }
    return commands_;
}

void Session::publish(const char* state, const char* reason, size_t total, size_t done, size_t failed,
                      size_t quarantined, const std::string& current) {
    const std::string target = dir_ + "/shader_warmup.status";
    const std::string temp = target + ".tmp";
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) return;
    out << "version=1\n"
        << "run_id=" << run_id_ << '\n'
        << "translator=" << translator << '\n'
        << "holding=" << holding << '\n'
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
