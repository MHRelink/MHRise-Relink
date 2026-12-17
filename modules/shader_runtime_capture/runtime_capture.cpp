// SPDX-License-Identifier: GPL-3.0-or-later
#include "shader_runtime_capture/runtime_capture.h"

#include <fcntl.h>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include <algorithm>
#include <array>
#include <condition_variable>
#include <cstdio>
#include <deque>
#include <mutex>
#include <pthread.h>
#include <sys/resource.h>
#include <thread>
#include <unordered_set>

namespace nvn::shader_runtime_capture {
static bool append_record(const std::string& data_dir, uint64_t print, uint32_t stage, const uint8_t* control,
                          const uint8_t* code, uint32_t size, uint64_t variant);
namespace {
constexpr uint64_t kMaxJournalBytes = uint64_t(1) << 30;
constexpr uint32_t kMaxCodeBytes = 16u << 20;
constexpr size_t kFramePrefixBytes = 4;
constexpr size_t kFrameSuffixBytes = 8;
constexpr uint32_t kJournalVersion = 1;
constexpr size_t kQueueLimitBytes = 32u << 20;

uint64_t fnv_update(uint64_t hash, const uint8_t* data, size_t size) {
    for (size_t i = 0; i < size; ++i) hash = (hash ^ data[i]) * 0x100000001b3ULL;
    return hash;
}

void put_le32(uint8_t* p, uint32_t value) {
    for (unsigned i = 0; i < 4; ++i) p[i] = static_cast<uint8_t>(value >> (8 * i));
}

void put_le64(uint8_t* p, uint64_t value) {
    for (unsigned i = 0; i < 8; ++i) p[i] = static_cast<uint8_t>(value >> (8 * i));
}

bool write_all(int fd, const void* data, size_t size) {
    const auto* p = static_cast<const uint8_t*>(data);
    while (size) {
        const ssize_t n = write(fd, p, size);
        if (n <= 0) return false;
        p += n;
        size -= static_cast<size_t>(n);
    }
    return true;
}

bool read_header(int fd, uint64_t bound) {
    uint8_t header[12]{};
    return bound >= sizeof(header) && shader_pack::pread_exact(fd, header, sizeof(header), 0) &&
           header[0] == 'R' && header[1] == 'S' && header[2] == 'P' && header[3] == 'J' &&
           shader_pack::le32(header + 4) == kJournalVersion && shader_pack::le32(header + 8) == 0;
}

bool record_valid(int fd, uint64_t frame, uint32_t payload_size, uint64_t checksum, shader_pack::Shader& shader,
                  uint64_t& variant) {
    if (payload_size < 16 + shader_pack::kControlBytes + 1 ||
        payload_size > 16 + shader_pack::kControlBytes + kMaxCodeBytes)
        return false;
    uint8_t meta[16]{};
    if (!shader_pack::pread_exact(fd, meta, sizeof(meta), frame + kFramePrefixBytes)) return false;
    shader.print = shader_pack::le64(meta);
    shader.stage = shader_pack::le32(meta + 8);
    shader.size = shader_pack::le32(meta + 12);
    shader.source = 1;
    shader.record_offset = frame;
    shader.offset = frame + kFramePrefixBytes + sizeof(meta);
    if (shader.size > kMaxCodeBytes || payload_size != 16 + shader_pack::kControlBytes + shader.size ||
        frame + kFramePrefixBytes + payload_size + kFrameSuffixBytes < frame)
        return false;

    std::array<uint8_t, shader_pack::kControlBytes> control;
    if (!shader_pack::pread_exact(fd, control.data(), control.size(), shader.offset)) return false;
    const uint32_t magic = shader_pack::le32(control.data());
    const uint32_t stage_in_control = shader_pack::le32(control.data() + 0x714);
    const uint32_t begin = shader_pack::le32(control.data() + 0x700);
    const uint32_t constants_end = shader_pack::le32(control.data() + 0x704);
    if (!shader.print || shader.stage > 5 || magic != 0x98761234 || stage_in_control != shader.stage || !begin ||
        begin > shader.size || (constants_end && (constants_end < begin || constants_end > shader.size)))
        return false;

    // Validate the frame and rebuild the same variant as the pack builder in one read.
    uint64_t hash = fnv_update(0xcbf29ce484222325ULL, meta, sizeof(meta));
    hash = fnv_update(hash, control.data(), control.size());
    variant = 0xcbf29ce484222325ULL;
    std::array<uint8_t, 32 * 1024> chunk;
    uint32_t pos = 0;
    for (uint32_t limit : {begin, std::max(begin, constants_end), shader.size}) {
        while (pos < limit) {
            const uint32_t n = std::min<uint32_t>(limit - pos, chunk.size());
            if (!shader_pack::pread_exact(fd, chunk.data(), n, shader.offset + control.size() + pos)) return false;
            hash = fnv_update(hash, chunk.data(), n);
            if (pos < std::max(begin, constants_end)) variant = fnv_update(variant, chunk.data(), n);
            pos += n;
        }
        if (limit == begin && variant != shader.print) return false;
    }
    if (hash != checksum) return false;
    variant = fnv_update(variant, control.data(), control.size());
    shader.payload_hash = checksum;
    return true;
}

struct ScanResult {
    uint64_t valid_end = 12;
    std::vector<shader_pack::Shader> shaders;
};

bool scan(int fd, uint64_t bound, ScanResult& result, std::unordered_set<uint64_t>* seen = nullptr) {
    result = {};
    if (!read_header(fd, bound)) return false;
    uint64_t at = 12;
    while (at < bound) {
        uint8_t prefix[4]{};
        if (bound - at < kFramePrefixBytes || !shader_pack::pread_exact(fd, prefix, sizeof(prefix), at)) break;
        const uint32_t size = shader_pack::le32(prefix);
        if (size < 16 + shader_pack::kControlBytes + 1 ||
            size > 16 + shader_pack::kControlBytes + kMaxCodeBytes)
            break;
        const uint64_t frame_end = at + kFramePrefixBytes + size + kFrameSuffixBytes;
        if (frame_end < at || frame_end > bound) break;  // incomplete tail: ignored
        uint8_t tail[8]{};
        if (!shader_pack::pread_exact(fd, tail, sizeof(tail), at + kFramePrefixBytes + size)) break;
        const uint64_t checksum = shader_pack::le64(tail);
        shader_pack::Shader shader;
        uint64_t variant;
        if (record_valid(fd, at, size, checksum, shader, variant)) {
            if (seen) seen->insert(variant);
            else result.shaders.push_back(shader);
        }
        // A complete but corrupt frame is isolated; its declared length lets us
        // continue safely at the next frame boundary.
        at = frame_end;
        result.valid_end = at;
    }
    return true;
}

struct Writer {
    std::mutex mutex;
    int fd = -1;
    std::string path;
    uint64_t known_end = 0;
    std::unordered_set<uint64_t> seen;
};

struct CaptureItem {
    std::string dir;
    uint64_t print = 0, variant = 0, key = 0;
    uint32_t stage = 0;
    std::vector<uint8_t> control, code;
    size_t bytes = 0;
};

struct CaptureQueue {
    std::mutex mutex;
    std::condition_variable cv;
    std::deque<CaptureItem> jobs;
    std::unordered_set<uint64_t> queued;
    size_t bytes = 0;
    bool started = false;
};

CaptureQueue& capture_queue() {
    static CaptureQueue* queue = new CaptureQueue();  // process-lifetime worker state
    return *queue;
}

class AdvisoryFileLock {
  public:
    explicit AdvisoryFileLock(int fd) noexcept : fd_(fd) {}
    ~AdvisoryFileLock() noexcept { (void)flock(fd_, LOCK_UN); }
    AdvisoryFileLock(const AdvisoryFileLock&) = delete;
    AdvisoryFileLock& operator=(const AdvisoryFileLock&) = delete;

  private:
    int fd_;
};

void capture_worker() {
    pthread_setname_np(pthread_self(), "ShaderCapture");
    setpriority(PRIO_PROCESS, static_cast<id_t>(gettid()), 19);
    CaptureQueue& q = capture_queue();
    for (;;) {
        CaptureItem item;
        {
            std::unique_lock<std::mutex> lock(q.mutex);
            q.cv.wait(lock, [&] { return !q.jobs.empty(); });
            item = std::move(q.jobs.front());
            q.jobs.pop_front();
        }
        bool ok = false;
        try {
            ok = append_record(item.dir, item.print, item.stage, item.control.data(), item.code.data(),
                               static_cast<uint32_t>(item.code.size()), item.variant);
        } catch (...) {
            ok = false;
        }
        std::lock_guard<std::mutex> lock(q.mutex);
        q.bytes -= item.bytes;
        if (!ok) q.queued.erase(item.key);
    }
}

Writer& writer() {
    static Writer instance;
    return instance;
}
}  // namespace

bool open_snapshot(const std::string& path, Snapshot& out) {
    close_snapshot(out);
    const int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    struct stat st {};
    if (fstat(fd, &st) != 0 || st.st_size < 12 || static_cast<uint64_t>(st.st_size) > kMaxJournalBytes) {
        close(fd);
        return false;
    }
    const uint64_t snapshot_size = static_cast<uint64_t>(st.st_size);
    ScanResult parsed;
    if (!scan(fd, snapshot_size, parsed)) {
        close(fd);
        return false;
    }
    out.fd = fd;
    out.size = snapshot_size;
    out.source_id = shader_pack::identity(fd, false);
    out.shaders = std::move(parsed.shaders);
    return true;
}

void close_snapshot(Snapshot& snapshot) {
    if (snapshot.fd >= 0) close(snapshot.fd);
    snapshot.fd = -1;
    snapshot.size = 0;
    snapshot.source_id.clear();
    snapshot.shaders.clear();
}

static bool append_record(const std::string& data_dir, uint64_t print, uint32_t stage, const uint8_t* control,
                          const uint8_t* code, uint32_t size, uint64_t variant) {
    if (!print || !control || !code || !size || size > kMaxCodeBytes || stage > 5) return false;
    const uint32_t begin = shader_pack::le32(control + 0x700);
    const uint32_t constants_end = shader_pack::le32(control + 0x704);
    if (shader_pack::le32(control) != 0x98761234 || shader_pack::le32(control + 0x714) != stage || !begin ||
        begin > size || (constants_end && (constants_end < begin || constants_end > size)))
        return false;
    Writer& w = writer();
    std::lock_guard<std::mutex> guard(w.mutex);
    const std::string path = data_dir + "/rise_shaders.runtime.rspj";
    if (w.fd < 0 || w.path != path) {
        if (w.fd >= 0) close(w.fd);
        w.fd = open(path.c_str(), O_RDWR | O_CREAT | O_CLOEXEC, 0664);
        w.path = path;
        w.seen.clear();
        w.known_end = 0;
    }
    if (w.fd < 0 || flock(w.fd, LOCK_EX) != 0) return false;
    AdvisoryFileLock file_lock(w.fd);
    bool ok = false;
    struct stat st {};
    if (fstat(w.fd, &st) != 0 || st.st_size < 0 || static_cast<uint64_t>(st.st_size) > kMaxJournalBytes) goto done;
    if (st.st_size == 0) {
        const uint8_t header[12] = {'R', 'S', 'P', 'J', 1, 0, 0, 0, 0, 0, 0, 0};
        if (lseek(w.fd, 0, SEEK_SET) < 0 || !write_all(w.fd, header, sizeof(header))) goto done;
        st.st_size = sizeof(header);
        w.seen.clear();
        w.known_end = sizeof(header);
    }
    {
        ScanResult parsed;
        if (static_cast<uint64_t>(st.st_size) != w.known_end) {
            w.seen.clear();
            if (!scan(w.fd, static_cast<uint64_t>(st.st_size), parsed, &w.seen)) goto done;
            if (parsed.valid_end < static_cast<uint64_t>(st.st_size) && ftruncate(w.fd, parsed.valid_end) != 0) goto done;
            w.known_end = parsed.valid_end;
        } else {
            parsed.valid_end = w.known_end;
        }
        if (w.seen.find(variant) != w.seen.end()) {
            ok = true;
            goto done;
        }
        uint64_t actual_print = 0xcbf29ce484222325ULL;
        actual_print = fnv_update(actual_print, code, begin);
        if (actual_print != print) goto done;
        const uint32_t payload_size = static_cast<uint32_t>(16 + shader_pack::kControlBytes + size);
        const uint64_t frame_bytes = kFramePrefixBytes + payload_size + kFrameSuffixBytes;
        if (parsed.valid_end > kMaxJournalBytes - frame_bytes) goto done;
        uint8_t prefix[4], meta[16];
        put_le32(prefix, payload_size);
        put_le64(meta, print);
        put_le32(meta + 8, stage);
        put_le32(meta + 12, size);
        uint64_t hash = 0xcbf29ce484222325ULL;
        hash = fnv_update(hash, meta, sizeof(meta));
        hash = fnv_update(hash, control, shader_pack::kControlBytes);
        hash = fnv_update(hash, code, size);
        uint8_t suffix[8];
        put_le64(suffix, hash);
        if (lseek(w.fd, static_cast<off_t>(parsed.valid_end), SEEK_SET) < 0 || !write_all(w.fd, prefix, sizeof(prefix)) ||
            !write_all(w.fd, meta, sizeof(meta)) || !write_all(w.fd, control, shader_pack::kControlBytes) ||
            !write_all(w.fd, code, size) || !write_all(w.fd, suffix, sizeof(suffix)))
            goto done;
        w.seen.insert(variant);
        w.known_end = parsed.valid_end + frame_bytes;
        ok = true;
    }
done:
    return ok;
}

bool enqueue(const std::string& data_dir, uint64_t print, uint32_t stage, const uint8_t* control,
             const uint8_t* code, uint32_t size, size_t (*copy)(void*, const void*, size_t)) {
    if (!print || !control || !code || !copy || !size || size > kMaxCodeBytes || stage > 5) return false;
    const uint32_t begin = shader_pack::le32(control + 0x700);
    const uint32_t constants_end = shader_pack::le32(control + 0x704);
    if (shader_pack::le32(control) != 0x98761234 || shader_pack::le32(control + 0x714) != stage || !begin ||
        begin > size || (constants_end && (constants_end < begin || constants_end > size)))
        return false;

    CaptureQueue* queue = nullptr;
    uint64_t key = 0;
    const size_t bytes = shader_pack::kControlBytes + size;
    bool inserted = false;
    try {
        CaptureQueue& q = capture_queue();
        {
            std::lock_guard<std::mutex> lock(q.mutex);
            if (bytes > kQueueLimitBytes || q.bytes > kQueueLimitBytes - bytes) return false;
            q.bytes += bytes;
            queue = &q;
        }
        CaptureItem item;
        item.code.resize(size);
        if (copy(item.code.data(), code, size) != size) {
            std::lock_guard<std::mutex> lock(q.mutex);
            q.bytes -= bytes;
            return false;
        }
        uint64_t variant = print;
        if (constants_end > begin) variant = fnv_update(variant, item.code.data() + begin, constants_end - begin);
        item.variant = fnv_update(variant, control, shader_pack::kControlBytes);
        item.key = key = fnv_update(item.variant, reinterpret_cast<const uint8_t*>(data_dir.data()), data_dir.size());
        {
            std::lock_guard<std::mutex> lock(q.mutex);
            if (!q.queued.insert(key).second) {
                q.bytes -= bytes;
                return true;
            }
            inserted = true;
            if (!q.started) {
                std::thread(capture_worker).detach();
                q.started = true;
            }
            item.dir = data_dir;
            item.print = print;
            item.stage = stage;
            item.bytes = bytes;
            item.control.assign(control, control + shader_pack::kControlBytes);
            q.jobs.push_back(std::move(item));
        }
        q.cv.notify_one();
        return true;
    } catch (...) {
        if (queue) {
            try {
                std::lock_guard<std::mutex> lock(queue->mutex);
                queue->bytes -= bytes;
                if (inserted) queue->queued.erase(key);
            } catch (...) {
            }
        }
        return false;
    }
}

}  // namespace nvn::shader_runtime_capture
