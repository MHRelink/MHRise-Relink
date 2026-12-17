#include "thermal_hud/thermal_hud.h"

#include <dlfcn.h>
#include <pthread.h>
#include <time.h>

#include <atomic>
#include <cerrno>
#include <cctype>
#include <cstdint>
#include <climits>
#include <cstdlib>
#include <cstring>

#include "nnsdk/nvn/flags.h"

namespace nvn::thermal_hud {
namespace {
constexpr int kMaxThermalZones = 200;
constexpr int kMaxCpuGpuZones = 64;
constexpr int kHeadroomSampleEvery = 6;  // Six 2-second cycles stay above Android's 10-second API interval.
constexpr size_t kSensorLineBytes = 64;
constexpr uint64_t kIdleTimeoutSeconds = 15;

struct AThermalManager;
using AcquireThermalManager = AThermalManager* (*)();
using GetThermalHeadroom = float (*)(AThermalManager*, int);
using ReleaseThermalManager = void (*)(AThermalManager*);

std::atomic<int> g_cpu_gpu_celsius{INT_MIN};
std::atomic<int> g_battery_celsius{INT_MIN};
std::atomic<float> g_headroom{-1.0f};
std::atomic<uint64_t> g_last_request_seconds{0};
std::atomic<bool> g_sampler_running{false};

uint64_t monotonic_seconds() {
    timespec now{};
    return clock_gettime(CLOCK_MONOTONIC, &now) == 0 ? static_cast<uint64_t>(now.tv_sec) : 0;
}

bool recently_requested() {
    const uint64_t now = monotonic_seconds();
    const uint64_t last = g_last_request_seconds.load(std::memory_order_relaxed);
    return now && last && now >= last && now - last < kIdleTimeoutSeconds;
}

void start_sampler();

bool read_line(const char* path, char (&line)[kSensorLineBytes]) {
    FILE* file = std::fopen(path, "r");
    if (!file) return false;
    bool valid = std::fgets(line, sizeof line, file) != nullptr;
    if (valid && !std::strchr(line, '\n') && std::fgetc(file) != EOF) valid = false;
    std::fclose(file);
    if (!valid) return false;

    size_t length = std::strlen(line);
    while (length && std::isspace(static_cast<unsigned char>(line[length - 1]))) line[--length] = '\0';
    size_t first = 0;
    while (line[first] && std::isspace(static_cast<unsigned char>(line[first]))) ++first;
    if (first) std::memmove(line, line + first, std::strlen(line + first) + 1);
    return line[0] != '\0';
}

bool parse_integer(const char* text, long& value) {
    errno = 0;
    char* end = nullptr;
    value = std::strtol(text, &end, 10);
    if (end == text || errno == ERANGE) return false;
    while (*end && std::isspace(static_cast<unsigned char>(*end))) ++end;
    return *end == '\0';
}

int zone_celsius(const char* path) {
    char line[kSensorLineBytes]{};
    long value;
    if (!read_line(path, line) || !parse_integer(line, value)) return INT_MIN;
    if (value > 1000 || value < -1000) value /= 1000;
    return value > -40 && value < 200 ? static_cast<int>(value) : INT_MIN;
}

int battery_reading() {
    for (const char* path : {"/sys/class/power_supply/battery/temp", "/sys/class/power_supply/Battery/temp"}) {
        char line[kSensorLineBytes]{};
        long value;
        if (!read_line(path, line) || !parse_integer(line, value)) continue;
        const long celsius = value / 10;
        if (celsius > -40 && celsius < 100) return static_cast<int>(celsius);
    }
    return INT_MIN;
}

bool cpu_or_gpu_zone(const char* type) {
    char lower[kSensorLineBytes];
    size_t length = std::strlen(type);
    if (length >= sizeof lower) return false;
    for (size_t i = 0; i <= length; ++i) lower[i] = static_cast<char>(std::tolower(static_cast<unsigned char>(type[i])));

    for (const char* excluded : {"trip", "skin", "batt", "charg", "usb", "modem", "pa_", "pmic", "xo", "wifi", "camera", "flash"})
        if (std::strstr(lower, excluded)) return false;
    for (const char* included : {"cpu", "gpu", "g3d", "soc", "big", "mid", "little", "tsens", "apc", "cluster"})
        if (std::strstr(lower, included)) return true;
    return false;
}

void sample() {
    char zones[kMaxCpuGpuZones][96]{};
    int zone_count = 0;
    for (int i = 0; i < kMaxThermalZones && zone_count < kMaxCpuGpuZones; ++i) {
        char type_path[96], temp_path[96], mode_path[96];
        std::snprintf(type_path, sizeof type_path, "/sys/class/thermal/thermal_zone%d/type", i);
        std::snprintf(temp_path, sizeof temp_path, "/sys/class/thermal/thermal_zone%d/temp", i);
        std::snprintf(mode_path, sizeof mode_path, "/sys/class/thermal/thermal_zone%d/mode", i);

        char type[kSensorLineBytes]{};
        if (!read_line(type_path, type) || !cpu_or_gpu_zone(type)) continue;
        char mode[kSensorLineBytes]{};
        if (read_line(mode_path, mode) && std::strncmp(mode, "disabled", 8) == 0) continue;
        if (zone_celsius(temp_path) == INT_MIN) continue;
        std::snprintf(zones[zone_count++], sizeof zones[0], "%s", temp_path);
    }

    void* android = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
    const auto acquire = android ? reinterpret_cast<AcquireThermalManager>(dlsym(android, "AThermal_acquireManager")) : nullptr;
    const auto get_headroom = android ? reinterpret_cast<GetThermalHeadroom>(dlsym(android, "AThermal_getThermalHeadroom")) : nullptr;
    const auto release = android ? reinterpret_cast<ReleaseThermalManager>(dlsym(android, "AThermal_releaseManager")) : nullptr;
    AThermalManager* manager = acquire && get_headroom && release ? acquire() : nullptr;
    NVN_LOG("thermal HUD: %d CPU/GPU zones, Android headroom %s\n", zone_count, manager ? "available" : "unavailable");

    int headroom_cycle = 0;
    while (recently_requested()) {
        int hottest = INT_MIN;
        for (int i = 0; i < zone_count; ++i) hottest = std::max(hottest, zone_celsius(zones[i]));
        g_cpu_gpu_celsius.store(hottest, std::memory_order_relaxed);
        g_battery_celsius.store(battery_reading(), std::memory_order_relaxed);

        if (headroom_cycle == 0) {
            const float value = manager ? get_headroom(manager, 0) : -1.0f;
            g_headroom.store(value >= 0.0f ? value : -1.0f, std::memory_order_relaxed);
        }
        headroom_cycle = (headroom_cycle + 1) % kHeadroomSampleEvery;

        timespec delay{2, 0};
        while (nanosleep(&delay, &delay) < 0 && errno == EINTR) {}
    }

    if (manager) release(manager);
    if (android) dlclose(android);
    g_cpu_gpu_celsius.store(INT_MIN, std::memory_order_relaxed);
    g_battery_celsius.store(INT_MIN, std::memory_order_relaxed);
    g_headroom.store(-1.0f, std::memory_order_relaxed);
    g_sampler_running.store(false, std::memory_order_release);
    if (recently_requested()) start_sampler();
}

void start_sampler() {
    bool expected = false;
    if (!g_sampler_running.compare_exchange_strong(expected, true, std::memory_order_acq_rel)) return;
    pthread_t thread;
    const int result = pthread_create(&thread, nullptr, [](void*) -> void* {
        pthread_setname_np(pthread_self(), "Thermal");
        sample();
        return nullptr;
    }, nullptr);
    if (result != 0) {
        g_sampler_running.store(false, std::memory_order_release);
        NVN_LOG("thermal HUD: sampler thread failed (%d)\n", result);
    } else {
        pthread_detach(thread);
    }
}
}  // namespace

bool enabled() {
    return !NVN_FLAG("no_hud_heat");
}

Reading current() {
    g_last_request_seconds.store(monotonic_seconds(), std::memory_order_relaxed);
    start_sampler();
    const int chip = g_cpu_gpu_celsius.load(std::memory_order_relaxed);
    if (chip != INT_MIN) return format_temperature(chip, TemperatureSource::cpu_gpu);
    const int battery = g_battery_celsius.load(std::memory_order_relaxed);
    if (battery != INT_MIN) return format_temperature(battery, TemperatureSource::battery);
    return format(g_headroom.load(std::memory_order_relaxed));
}

}  // namespace nvn::thermal_hud
