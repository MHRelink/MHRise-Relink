// SPDX-License-Identifier: GPL-3.0-or-later
// Included in program.cpp to reuse its private translation and cache-key path.
struct WarmupWork {
    nvn::shader_pack::Shader shader;
    int fd = -1;
    const std::string* source;
    std::string record;
    bool solo;
    bool heavy() const { return shader.stage == 5 && shader.size >= 64 * 1024; }
};

std::string warm_record_id(const nvn::shader_pack::Shader& s) {
    char id[128];
    snprintf(id, sizeof(id), "%u:%u:%llu:%016llx", s.stage, s.size,
             (unsigned long long)s.record_offset, (unsigned long long)s.payload_hash);
    return id;
}

std::atomic<bool> warm_holding{false};
std::atomic<WarmClock::rep> warm_progress{0};

enum class WarmResult { pending, ok, invalid, translation, allocation_oom, translation_oom, backoff, storage, timeout };
struct WarmSlot {
    const WarmupWork* item = nullptr;
    WarmResult result = WarmResult::pending;
    WarmClock::time_point translating{}, retry_at{};
    unsigned reported = 0, allocation_failures = 0, translation_failures = 0;
    std::string variant;
    bool ready = false;
};
struct WarmPool {
    std::array<WarmSlot, 6> slots{};
    std::mutex mutex;
    std::condition_variable cv;
    bool stop = false, dirty = false;
};
thread_local WarmPool* t_pool;
thread_local WarmSlot* t_slot;

// Wait for the coordinator to publish the actual miss before entering the compiler.
bool warmup_begin(std::string variant) {
    std::unique_lock lock(t_pool->mutex);
    if (t_pool->stop || t_slot->result == WarmResult::timeout) return false;
    t_slot->variant = std::move(variant);
    t_slot->ready = t_pool->dirty = true;
    t_pool->cv.notify_all();
    t_pool->cv.wait(lock, [] { return t_pool->stop || !t_slot->ready; });
    return !t_pool->stop && t_slot->result != WarmResult::timeout;
}

bool warmup_end() {
    std::lock_guard lock(t_pool->mutex);
    t_slot->translating = {};
    t_pool->dirty = true;
    t_pool->cv.notify_all();
    return !t_pool->stop && t_slot->result != WarmResult::timeout;
}

void warmup_loop(const std::string& dir, int pack_fd, const std::string& pack_identity) {
    using namespace std::chrono_literals;
    pthread_setname_np(pthread_self(), "ShaderWarmup");
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
    nvn::shader_runtime_capture::Snapshot sidecar;
#endif
    struct Cleanup {
        int fd;
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
        nvn::shader_runtime_capture::Snapshot& snapshot;
#endif
        ~Cleanup() {
            warm_holding = false;
            if (fd >= 0) close(fd);
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
            nvn::shader_runtime_capture::close_snapshot(snapshot);
#endif
        }
    } cleanup{pack_fd,
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
              sidecar
#endif
    };
    size_t total = 0, done = 0, failed = 0, quarantined_count = 0, deferred = 0;
    nvn::shader_warmup::Session session;
    session.translator = std::to_string(NVN_TRADUCTOR_HUELLA);
    auto finish = [&](const char* state, const char* reason) {
        warm_holding = session.holding = false;
        session.publish(state, reason, total, done, failed, quarantined_count, "");
    };
    if (!session.open(dir, "pending", 0)) {
        NVN_LOG("shader warm-up: couldn't open resume progress (errno %d: %s)\n", errno, strerror(errno));
        finish("failed", "resume_write_failed");
        return;
    }
    bool interrupted = false;
#if defined(RISE_SHADER_FAULT_ISOLATION_MODULE)
    auto& quarantine = shader_quarantine();
    session.translator = quarantine.translator();
    interrupted = quarantine.recover_running(dir + "/shader_warmup.status");
#endif
    session.holding = warm_holding;
    session.publish("starting", "reading_sources", 0, 0, 0, 0, "");
    std::vector<nvn::shader_pack::Shader> base_shaders;
    const bool pack_ok = pack_fd >= 0 && nvn::shader_pack::read_fd(pack_fd, base_shaders);
    if (pack_fd >= 0 && !pack_ok) NVN_LOG("shader warm-up: invalid or unsupported rise_shaders.pack snapshot\n");
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
    const bool sidecar_ok = nvn::shader_runtime_capture::open_snapshot(dir + "/rise_shaders.runtime.rspj", sidecar);
    if (!sidecar_ok) nvn::shader_runtime_capture::close_snapshot(sidecar);
#endif
    std::string aggregate_source;
    if (pack_ok) aggregate_source += "pack:" + pack_identity;
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
    if (sidecar_ok) {
        if (!aggregate_source.empty()) aggregate_source += ';';
        aggregate_source += "rspj:" + sidecar.source_id + ":" + std::to_string(sidecar.size);
    }
#endif
    if (aggregate_source.empty()) {
        finish("failed", "no_valid_shader_sources");
        return;
    }
    session.set_source_id(aggregate_source);

    auto& cache = nvn::spirv_cache::global();
    const auto deadline = WarmClock::now() + 60s;
    while (!cache.wait_loaded(250ms)) {
        const auto command = session.poll();
        if (command.background) warm_holding = false;
        if (command.skip) return finish("skipped", "skip_this_run");
        if (WarmClock::now() > deadline) return finish("failed", "spirv_cache_timeout");
        session.holding = warm_holding;
        session.publish("waiting", "spirv_cache", 0, 0, 0, 0, "");
    }
    const auto stats = cache.stats();
    if (stats.previous > stats.loaded) warm_holding = false;
    if ((!stats.loaded || stats.rebuilt || stats.cut) && !session.clear_resume()) {
        NVN_LOG("shader warm-up: couldn't clear stale resume records (errno %d: %s)\n", errno, strerror(errno));
        return finish("failed", "resume_write_failed");
    }
    const bool fast = NVN_FLAG("warmup_fast"), all = NVN_FLAG("warmup_all");
    std::vector<WarmupWork> work;
    auto add_source = [&](const auto& entries, int fd, const std::string& id) {
        for (auto shader : entries) {
            std::string record = warm_record_id(shader);
            bool solo = false;
#if defined(RISE_SHADER_FAULT_ISOLATION_MODULE)
            solo = quarantine.suspect(id, record);
#endif
            if (!solo && !nvn::shader_warmup::eligible(shader.stage, shader.size, fd != pack_fd, fast, all)) continue;
            ++total;
            if (session.already_done(id, record)) {
                ++done;
#if defined(RISE_SHADER_FAULT_ISOLATION_MODULE)
                if (solo) quarantine.resolved(id, record);
#endif
                continue;
            }
#if defined(RISE_SHADER_FAULT_ISOLATION_MODULE)
            if (quarantine.contains(id, record)) {
                ++failed;
                ++quarantined_count;
                continue;
            }
#endif
            work.push_back({shader, fd, &id, std::move(record), solo});
        }
    };
    const std::string pack_id = "pack:" + pack_identity;
    if (pack_ok) add_source(base_shaders, pack_fd, pack_id);
    std::vector<nvn::shader_pack::Shader>().swap(base_shaders);
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
    const std::string journal_id = "rspj:" + sidecar.source_id;
    if (sidecar_ok) add_source(sidecar.shaders, sidecar.fd, journal_id);
    std::vector<nvn::shader_pack::Shader>().swap(sidecar.shaders);
#endif
    std::stable_sort(work.begin(), work.end(), [](const auto& a, const auto& b) {
        if (a.solo != b.solo) return a.solo;
        if ((a.shader.stage == 5) != (b.shader.stage == 5)) return a.shader.stage == 5;
        return a.shader.stage == 5 && a.shader.size > b.shader.size;
    });
    size_t successful_this_run = 0;
    const unsigned cores = std::thread::hardware_concurrency();
    const unsigned count = warm_holding ? std::clamp(cores > 2 ? cores - 2 : 2u, 2u, 6u) : 1u;
    NVN_LOG("shader warm-up: %zu eligible, %zu resumed, %zu quarantined, %u workers\n", total, done, failed, count);
    const bool full = pack_ok && !fast && !NVN_FLAG("warmup_background");
    if (work.empty()) {
        if (full && total && !failed) cache.drop_previous();
        return finish(failed ? "partial" : "complete", failed ? "shaders_quarantined" : "no_pending_shaders");
    }

    // Only the coordinator updates progress, control, quarantine and the work queue. Workers own their buffers.
    using Result = WarmResult;
    auto pool = std::make_shared<WarmPool>();
    auto& slots = pool->slots;
    auto& cv = pool->cv;
    auto worker = [pool](WarmSlot& slot) {
        pthread_setname_np(pthread_self(), "ShaderPrep");
        t_pool = pool.get();
        t_slot = &slot;
        t_prefetch = t_warm = true;
        nvn::spirv_cache::fresh_only_here() = true;
        auto& cache = nvn::spirv_cache::global();
        bool lowered = false;
        std::vector<uint8_t> control, code;
        std::unique_lock lock(pool->mutex);
        while (true) {
            pool->cv.wait(lock, [&] { return pool->stop || (slot.item && slot.result == Result::pending); });
            if (pool->stop) return;
            // A skipped run can close both source snapshots while this worker is still reading.
            const auto shader = slot.item->shader;
            const unsigned translation_failures = slot.translation_failures;
            bool loaded = translation_failures != 0;
            const int fd = loaded ? -1 : fcntl(slot.item->fd, F_DUPFD_CLOEXEC, 0);
            lock.unlock();
            if (!warm_holding && !lowered) {
                lowered = true;
                setpriority(PRIO_PROCESS, static_cast<id_t>(gettid()), 19);
                nvn::pin_background_thread();
            }
            Result result = fd < 0 && !loaded ? Result::storage : Result::invalid;
            try {
                if (fd >= 0) {
                    struct Close { int fd; ~Close() { close(fd); } } file{fd};
                    loaded = nvn::shader_pack::read_record_fd(fd, shader, control, code, 0x1000);
                }
                if (loaded) {
                    nvn::ProgramStage stage;
                    stage.code = reinterpret_cast<uint64_t>(code.data());
                    stage.control = control.data();
                    set_stage_constants(stage);
                    if (code_print(stage, shader.size) == shader.print) {
                        result = Result::translation;
                        if (translate_stage(stage, ~0ull, 0, code.size()) && stage.print == shader.print) {
                            cache.wait_idle();
                            result = cache.persisted(stage.cache_key) ? Result::ok : Result::storage;
                        }
                    }
                }
            } catch (const std::bad_alloc&) {
                result = loaded ? Result::translation_oom : Result::allocation_oom;
                if (!loaded || !nvn::shader_warmup::retry_delay(true, translation_failures + 1).count()) {
                    std::vector<uint8_t>().swap(control);
                    std::vector<uint8_t>().swap(code);
                }
            } catch (...) {
                result = Result::translation;
            }
            lock.lock();
            slot.translating = {};
            if (pool->stop || slot.result == Result::timeout) return;
            slot.result = result;
            pool->cv.notify_all();
        }
    };
    std::vector<std::thread> workers;
    workers.reserve(count);
    struct Join {
        WarmPool& pool;
        std::vector<std::thread>& workers;
        ~Join() {
            {
                std::lock_guard lock(pool.mutex);
                pool.stop = true;
                for (size_t i = 0; i < workers.size(); ++i) {
                    auto& slot = pool.slots[i];
                    if (slot.item && (slot.result == Result::timeout || slot.result == Result::pending))
                        workers[i].detach();  // A compiler call cannot be interrupted or joined on skip.
                    slot.item = nullptr;
                }
            }
            pool.cv.notify_all();
            for (auto& t : workers) if (t.joinable()) t.join();
        }
    } join{*pool, workers};
    for (unsigned i = 0; i < count && i < work.size(); ++i) {
        try { workers.emplace_back(worker, std::ref(slots[i])); }
        catch (...) { break; }
    }
    if (workers.empty()) return finish("failed", "thread_creation_failed");
    const auto isolate = [&](const WarmupWork& item, const WarmSlot& slot) {
        const auto result = slot.result;
        ++failed;
#if defined(RISE_SHADER_FAULT_ISOLATION_MODULE)
        if (quarantine.add(*item.source, item.record, result == Result::timeout ? slot.variant : "")) ++quarantined_count;
#endif
        NVN_LOG("shader warm-up: isolated %s (%s)\n", item.record.c_str(), result == Result::invalid ? "invalid_record" :
                result == Result::timeout ? "translation_timeout" : "translation_failed");
        if (result != Result::timeout) return;
        const std::string folder = dir + "/shader_bad";
        mkdir(folder.c_str(), 0775);
        const std::string name = folder + "/" + std::to_string(item.shader.print) + "-" + std::to_string(item.shader.record_offset);
        std::vector<uint8_t> control, code;
        try {
            if (!nvn::shader_pack::read_record_fd(item.fd, item.shader, control, code)) return;
        } catch (const std::bad_alloc&) {
            return;  // The diagnostic copy is optional, especially while a stalled compiler still holds RAM.
        }
        std::ofstream sample(name + ".bin", std::ios::binary);
        sample.write(reinterpret_cast<const char*>(control.data()), control.size());
        sample.write(reinterpret_cast<const char*>(code.data()), code.size());
    };
    size_t next = 0;
    auto poll_at = WarmClock::time_point{}, background_at = WarmClock::now();
    long free_mb = 0;
    nvn::shader_warmup::Commands command;
    std::string last_state;
    auto publish_at = WarmClock::time_point{};
    std::unique_lock lock(pool->mutex);
    while (done + failed < total) {
        const auto now = WarmClock::now();
        if (now >= poll_at) {
            poll_at = now + 200ms;
            command = session.poll();
            if (command.background) warm_holding = false;
            if (command.skip || NVN_FLAG("no_shader_warmup") || NVN_FLAG("no_spirv_cache"))
                return finish("skipped", "skip_this_run");
            free_mb = available_mb();
        }
        unsigned active = 0, abandoned = 0;
        bool solo = false, heavy = false, retrying = false, changed = pool->dirty;
        pool->dirty = false;
        for (auto& slot : slots) {
            if (!slot.item) continue;
            const auto& item = *slot.item;
            if (slot.result == Result::timeout) { ++abandoned; continue; }
            if (slot.result == Result::backoff) { retrying = true; continue; }
            if (slot.translating != WarmClock::time_point{}) {
                const auto secs = std::chrono::duration_cast<std::chrono::seconds>(now - slot.translating).count();
                if (secs >= slot.reported + 30) {
                    slot.reported += 30;
                    NVN_LOG("shader warm-up: %s translating for %lld s\n", item.record.c_str(), (long long)secs);
                }
                if (secs >= 90) slot.result = Result::timeout;
            }
            if (slot.result == Result::pending) {
                ++active;
                solo |= item.solo;
                heavy |= item.heavy();
                continue;
            }
            if (slot.result == Result::storage) {
                NVN_LOG("shader warm-up: cache entry not written for %s; stopping\n", item.record.c_str());
                return finish("failed", "spirv_cache_not_persisted");
            }
            if (slot.result == Result::allocation_oom || slot.result == Result::translation_oom) {
                const bool translating = slot.result == Result::translation_oom;
                const unsigned attempts = translating ? ++slot.translation_failures : ++slot.allocation_failures;
                const auto delay = nvn::shader_warmup::retry_delay(translating, attempts);
                if (delay.count()) {
                    slot.result = Result::backoff;
                    slot.retry_at = now + delay;
                    retrying = changed = true;
                    continue;
                }
                NVN_LOG("shader warm-up: %s out of memory after %u %s attempts, deferred until next start\n",
                        item.record.c_str(), attempts, translating ? "translation" : "allocation");
                ++deferred;
                ++failed;
            } else if (slot.result == Result::ok) {
                if (!session.mark_done(*item.source, item.record)) {
                    NVN_LOG("shader warm-up: resume append failed for %s (errno %d: %s)\n", item.record.c_str(), errno, strerror(errno));
                    return finish("failed", "resume_write_failed");
                }
                ++done;
                ++successful_this_run;
            } else isolate(item, slot);
#if defined(RISE_SHADER_FAULT_ISOLATION_MODULE)
            if (item.solo && (slot.result == Result::ok || quarantine.contains(*item.source, item.record)))
                quarantine.resolved(*item.source, item.record);
#endif
            if (slot.result != Result::timeout) slot = {};
            else ++abandoned;
            changed = true;
            warm_progress = now.time_since_epoch().count();
            if (!warm_holding) background_at = now + 50ms;
        }
        if (done + failed == total) break;
        if (abandoned == workers.size()) return finish("partial", "translation_timeout");
        const bool background = !warm_holding;
        const auto limit = nvn::shader_warmup::slots(workers.size(), free_mb, background, interrupted && successful_this_run < 300);
        const auto late = nvn::g_drop_stats.last_late_ns.load(std::memory_order_relaxed);
        const bool yield = background && (now < background_at || (late && now < background_at + 5s &&
            std::chrono::duration_cast<std::chrono::nanoseconds>(now.time_since_epoch()).count() - late < 250000000));
        // Retries re-enter through the same RAM, pause, foreground and single-heavy gates as new jobs.
        for (size_t i = 0; i < workers.size() && active < limit; ++i) {
            if (command.paused || yield || solo) break;
            auto& slot = slots[i];
            if (retrying) {
                if (slot.result != Result::backoff || now < slot.retry_at) continue;
            } else {
                if (next == work.size()) break;
                if (slot.item) continue;
            }
            const auto& item = retrying ? *slot.item : work[next];
            if ((item.solo && active) || (item.heavy() && heavy)) break;
            if (!retrying) slot.item = &work[next++];
            slot.result = Result::pending;
            ++active;
            solo |= item.solo;
            heavy |= item.heavy();
            changed = true;
        }
        const char* state = active ? "running" : command.paused ? "paused" : "waiting";
        const char* reason = solo ? "retry_alone" : active ? "" : command.paused ? "user_paused" :
                             !limit || retrying ? "low_memory" : "frame_pacing";
        const std::string marker = std::string(state) + reason + (background ? "bg" : "fg");
        if (changed || marker != last_state || now >= publish_at) {
            publish_at = now + 1s;
            std::string current;
            for (const auto& slot : slots) {
                if (!slot.item || slot.result != Result::pending ||
                    (!slot.ready && slot.translating == WarmClock::time_point{})) continue;
                if (!current.empty()) current += ',';
                current += *slot.item->source + "|" + slot.item->record;
                if (!slot.variant.empty()) current += "|" + slot.variant;
            }
            session.holding = !background;
            session.publish(state, reason, total, done, failed, quarantined_count, current);
            for (auto& slot : slots) {
                if (!slot.ready) continue;
                slot.ready = false;
                slot.reported = 0;
                slot.translating = WarmClock::now();
            }
            last_state = marker;
        }
        if (changed) cv.notify_all();
        cv.wait_for(lock, background ? 50ms : 200ms);
    }
    if (full && !failed && done == total) cache.drop_previous();
    finish(failed ? "partial" : "complete", deferred ? "low_memory" : failed ? "shaders_quarantined" : "");
}

void start_warmup() {
    using namespace std::chrono_literals;
    if (NVN_FLAG("no_shader_warmup") || NVN_FLAG("no_spirv_cache")) return;
    const char* data = getenv("NIER_DATA");
    const std::string dir = data ? data : "/sdcard/NieR";
    const int fd = open((dir + "/rise_shaders.pack").c_str(), O_RDONLY | O_CLOEXEC);
#if defined(RISE_SHADER_RUNTIME_CAPTURE_MODULE)
    if (fd < 0 && access((dir + "/rise_shaders.runtime.rspj").c_str(), R_OK) != 0) return;
#else
    if (fd < 0) return;
#endif
    const std::string source = fd >= 0 ? nvn::shader_pack::identity(fd) : std::string();
    warm_holding = !NVN_FLAG("warmup_background");
    warm_progress = WarmClock::now().time_since_epoch().count();
    try {
        std::thread([dir, fd, source] {
            try { warmup_loop(dir, fd, source); }
            catch (...) { warm_holding = false; NVN_LOG("shader warm-up: preparation interrupted\n"); }
        }).detach();
    } catch (...) {
        warm_holding = false;
        if (fd >= 0) close(fd);
        return;
    }
    // This once flag is independent of the cache's: worker translations re-enter open_spirv_cache().
    while (warm_holding) {
        if (WarmClock::now() - WarmClock::time_point(WarmClock::duration(warm_progress.load())) >= 180s) {
            NVN_LOG("shader warm-up: no progress for 180 seconds, continuing in background\n");
            warm_holding = false;
            break;
        }
        std::this_thread::sleep_for(100ms);
    }
}
