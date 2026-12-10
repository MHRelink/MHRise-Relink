#include "thermal_hud/thermal_hud.h"

#include <dlfcn.h>
#include <pthread.h>
#include <time.h>

#include <atomic>
#include <thread>

#include "nnsdk/nvn/flags.h"

namespace nvn::thermal_hud {
namespace {
struct AThermalManager;
std::atomic<float> g_headroom{-1.0f};

float headroom() {
    static const bool started = [] {
        std::thread([] {
            pthread_setname_np(pthread_self(), "Thermal");
            void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
            auto acquire = lib ? reinterpret_cast<AThermalManager* (*)()>(dlsym(lib, "AThermal_acquireManager")) : nullptr;
            auto get = lib ? reinterpret_cast<float (*)(AThermalManager*, int)>(dlsym(lib, "AThermal_getThermalHeadroom"))
                           : nullptr;
            AThermalManager* manager = acquire && get ? acquire() : nullptr;
            NVN_LOG("thermal headroom: %s\n", manager ? "yes" : "no (Android older than 12)");
            if (!manager) return;
            for (;;) {
                const float value = get(manager, 0);
                if (value == value) g_headroom.store(value, std::memory_order_relaxed);
                timespec delay{11, 0};
                nanosleep(&delay, nullptr);
            }
        }).detach();
        return true;
    }();
    (void)started;
    return g_headroom.load(std::memory_order_relaxed);
}
}  // namespace

bool enabled() {
    return !NVN_FLAG("no_hud_heat");
}

Reading current() {
    return format(headroom());
}

}  // namespace nvn::thermal_hud
