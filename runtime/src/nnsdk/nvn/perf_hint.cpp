// Pistas de rendimiento de Android (ADPF, Android 13 en adelante): los hilos críticos (el principal del juego, MainDraw y
// NvnSubmit, los de os.cpp) van en una sesión cuyo objetivo es lo que dura un frame (window.cpp, frame_period_ns), y en cada frame
// se le dice cuánto trabajó el más cargado. Así el sistema sube los relojes (y elige núcleos) para llegar al frame,
// en vez de bajarlos en cada espera del frame y subirlos tarde, que era lo que hacía el ritmo irregular en teléfonos
// fuera de la Flip: con Turnip en una Adreno 725, la GPU del frame en 1,4 ms y aun así frames de 40-80 ms sueltos.
// El trabajo de un hilo es su tiempo de CPU entre dos frames (lo que calculó; sus esperas no cuentan): la suma de los
// tres contaría dos veces lo que se solapa, el más cargado es el que marca el ritmo.
// El hilo que presenta mide e informa; otro crea, reagrupa y cierra la sesión. <datos>/no_adpf la cierra en vivo.
#include <dlfcn.h>
#include <pthread.h>
#include <sys/types.h>
#include <time.h>

#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <mutex>
#include <system_error>
#include <thread>
#include <utility>
#include <vector>

#include "nnsdk/nvn/commands.h"
#include "nnsdk/nvn/flags.h"
#include "nnsdk/nvn/nvn.h"

namespace nvn {

namespace {

struct APerformanceHintManager;
struct APerformanceHintSession;

struct Adpf {
    APerformanceHintManager* (*get_manager)() = nullptr;
    APerformanceHintSession* (*create_session)(APerformanceHintManager*, const int32_t*, size_t, int64_t) = nullptr;
    void (*close_session)(APerformanceHintSession*) = nullptr;
    int (*update_target)(APerformanceHintSession*, int64_t) = nullptr;
    int (*report)(APerformanceHintSession*, int64_t) = nullptr;
    int (*set_threads)(APerformanceHintSession*, const pid_t*, size_t) = nullptr;  // (Android 14)
    bool ok = false;
};

const Adpf& adpf() {
    static const Adpf api = [] {
        Adpf a;
        void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (lib) {
            a.get_manager = reinterpret_cast<decltype(a.get_manager)>(dlsym(lib, "APerformanceHint_getManager"));
            a.create_session = reinterpret_cast<decltype(a.create_session)>(dlsym(lib, "APerformanceHint_createSession"));
            a.close_session = reinterpret_cast<decltype(a.close_session)>(dlsym(lib, "APerformanceHint_closeSession"));
            a.update_target =
                reinterpret_cast<decltype(a.update_target)>(dlsym(lib, "APerformanceHint_updateTargetWorkDuration"));
            a.report = reinterpret_cast<decltype(a.report)>(dlsym(lib, "APerformanceHint_reportActualWorkDuration"));
            a.set_threads = reinterpret_cast<decltype(a.set_threads)>(dlsym(lib, "APerformanceHint_setThreads"));
        }
        a.ok = a.get_manager && a.create_session && a.close_session && a.update_target && a.report;
        NVN_LOG("performance hints (ADPF): %s\n", a.ok ? "yes" : "no (Android older than 13)");
        return a;
    }();
    return api;
}

// El reloj de CPU de otro hilo del proceso (el de pthread_getcpuclockid, desde su tid)
int64_t thread_cpu_ns(pid_t tid) {
    const clockid_t clock = static_cast<clockid_t>((~static_cast<unsigned>(tid) << 3) | 6);  // CPUCLOCK_SCHED por hilo
    timespec ts{};
    if (clock_gettime(clock, &ts) != 0) return -1;
    return int64_t{ts.tv_sec} * 1'000'000'000 + ts.tv_nsec;
}

class HintSession {
    using Clock = std::chrono::steady_clock;
    const Adpf& api;
    APerformanceHintSession* session = nullptr;
    std::vector<pid_t> requested, active;
    std::vector<int64_t> last_cpu;
    int64_t target = 0;
    unsigned failures = 0;
    Clock::time_point retry_at{};

    std::mutex mutex;
    std::condition_variable ready;
    std::thread worker;
    // A pending regroup or close reserves the handle and baselines while the worker drops the lock for Binder.
    int64_t regroup_period = 0;
    bool close_pending = false, stop = false;

    void close() {
        if (session) api.close_session(std::exchange(session, nullptr));
        active.clear();
        last_cpu.clear();
    }

    void retry_later() {
        ++failures;
        retry_at = Clock::now() + std::chrono::seconds(2);
    }

    void regroup(const std::vector<pid_t>& tids, int64_t period) {
        if (session && api.set_threads && api.set_threads(session, tids.data(), tids.size()) == 0) {
            active = tids;
        } else {
            // Android 13 has no setThreads; a failed update must not publish a fictitious membership either.
            close();
            auto* manager = api.get_manager();
            if (manager) {
                session = api.create_session(manager, tids.data(), tids.size(), period);
                if (session) {
                    active = tids;
                } else if (tids.size() > 1) {
                    std::vector<pid_t> accepted;
                    for (auto tid : tids) {
                        if (auto* probe = api.create_session(manager, &tid, 1, period)) {
                            api.close_session(probe);
                            accepted.push_back(tid);
                        }
                    }
                    if (!accepted.empty()) {
                        session = api.create_session(manager, accepted.data(), accepted.size(), period);
                        if (session) active = std::move(accepted);
                    }
                }
            }
            NVN_LOG("performance hints: %zu/%zu threads active, target %.1f ms\n", active.size(), tids.size(),
                    period / 1e6);
            target = period;
        }
        last_cpu.assign(active.size(), -1);
    }

    bool report_frame(int64_t period) {
        if (period != target) {
            if (api.update_target(session, period) != 0) return false;
            target = period;
        }

        // Work is the largest single-thread CPU delta, not the sum of overlapping work.
        int64_t work = 0;
        for (size_t i = 0; i < active.size(); ++i) {
            const int64_t now = thread_cpu_ns(active[i]);
            const int64_t last = std::exchange(last_cpu[i], now);
            if (last >= 0 && now > last) work = std::max(work, now - last);
        }
        if (work > 0) {
            if (api.report(session, work) != 0) return false;
            if (active == requested) failures = 0;
        }
        return true;
    }

    void run() {
        pthread_setname_np(pthread_self(), "PistasADPF");
        std::unique_lock lock(mutex);
        for (;;) {
            ready.wait(lock, [&] { return stop || close_pending || regroup_period; });
            if (stop || close_pending) {
                lock.unlock();
                close();
                lock.lock();
                if (stop) return;
                close_pending = false;
                continue;
            }
            const auto tids = requested;
            const auto period = regroup_period;
            lock.unlock();
            regroup(tids, period);
            lock.lock();
            if (close_pending || requested != tids) continue;
            regroup_period = 0;
            // A foreground change may make a refused TID eligible later. Bound probes on unsupported devices.
            if (active != requested) retry_later();
        }
    }

public:
    explicit HintSession(const Adpf& api) : api(api) {}
    HintSession(const HintSession&) = delete;
    HintSession& operator=(const HintSession&) = delete;
    ~HintSession() {
        {
            std::lock_guard lock(mutex);
            stop = true;
        }
        ready.notify_one();
        if (worker.joinable()) worker.join();
    }

    void frame(std::vector<pid_t> tids, int64_t period) {
        std::lock_guard lock(mutex);
        if (stop) return;
        if (requested != tids) {
            requested = std::move(tids);
            failures = 0;
            retry_at = {};
            regroup_period = requested.empty() ? 0 : period;
            if (requested.empty()) close_pending = true;  // A quick re-enable must not cancel the close.
        } else if (close_pending || regroup_period || requested.empty()) {
            return;
        } else if (active != requested && failures < 3 && Clock::now() >= retry_at) {
            regroup_period = period;
        } else {
            if (!session || report_frame(period)) return;
            retry_later();
            close_pending = true;
        }

        if (!worker.joinable()) {
            try {
                worker = std::thread(&HintSession::run, this);
            } catch (const std::system_error& e) {
                stop = true;
                NVN_LOG("performance hints: worker unavailable: %s\n", e.what());
                return;
            }
        }
        ready.notify_one();
    }
};

}  // namespace

void perf_hint_frame(int64_t period_ns) {
    if (!adpf().ok) return;
    static HintSession hints(adpf());
    auto tids = NVN_FLAG("no_adpf") ? std::vector<pid_t>{} : critical_threads();
    std::erase_if(tids, [](pid_t tid) { return tid <= 0; });
    std::sort(tids.begin(), tids.end());
    tids.erase(std::unique(tids.begin(), tids.end()), tids.end());
    hints.frame(std::move(tids), std::max<int64_t>(period_ns, 8'000'000));
}

}  // namespace nvn
