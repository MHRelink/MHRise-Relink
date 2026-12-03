#include "loader/rise_touch.h"
#include "loader/rise_palamute_ride.h"
#include "loader/application_lua.h"
#include "loader/live_read.h"
#include "loader/lua_values.h"
#include <android/log.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <lua.hpp>
#include <memory>
#include <mutex>
#include <string>

namespace rise_touch {
namespace {
using Clock = std::chrono::steady_clock;
std::atomic<unsigned> flags{Menu};
std::atomic<int64_t> sampled{0};
std::atomic<bool> interacting_now{false};
std::atomic<int64_t> last_sample{0}, retry_after{0};
std::mutex radial_mutex;
std::array<float, 5> radial{};
int64_t now_ms() { return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now().time_since_epoch()).count(); }
constexpr char game_state[] =
#include "rise_game_state.lua.h"
;
constexpr char radial_script[] =
#include "rise_radial_touch.lua.h"
;
struct Runtime {
    rise::ReadFrame frame;
    std::unique_ptr<lua_State, decltype(&lua_close)> vm{luaL_newstate(), lua_close};
    int state = LUA_NOREF;
    int radial_geometry = LUA_NOREF;
    int palamute_ride = LUA_NOREF;
    std::string last_error;
    Runtime(const Module &main, rise::Tdb &db, uintptr_t context, uintptr_t manager, uintptr_t base)
        : frame{main, db, context, manager, base} {
        if (!vm) throw std::runtime_error("Touch runtime allocation failed");
        auto *L = vm.get();
        luaL_requiref(L, "_G", luaopen_base, 1);
        lua_pop(L, 1);
        mod_lua::open_values(L);
        rise::open_live_read(L, frame);
        state = load(game_state);
        radial_geometry = load(radial_script);
        palamute_ride = rise_palamute_ride::load(L);
        if (palamute_ride == LUA_NOREF) error();
    }
    int load(const char *code) {
        auto *L = vm.get();
        if (luaL_loadstring(L, code) || lua_pcall(L, 0, 1, 0)) { error(); return LUA_NOREF; }
        return luaL_ref(L, LUA_REGISTRYINDEX);
    }
    void error() {
        const char *text = lua_tostring(vm.get(), -1);
        std::string message = text ? text : "Non-string touch module error";
        if (message != last_error) {
            __android_log_print(ANDROID_LOG_ERROR, "RiseTouch", "%s", message.c_str());
            last_error = std::move(message);
        }
        lua_pop(vm.get(), 1);
    }
};
}
unsigned state() {
    return now_ms() - sampled.load(std::memory_order_acquire) < 300 ? flags.load() : Menu;
}
bool radial_geometry(float out[5]) {
    const auto current = state();
    if (!(current & HuntHud) || (current & (Menu | ItemPouch))) return false;
    std::lock_guard lock(radial_mutex);
    if (radial[2] <= 0 || radial[3] <= 0) return false;
    std::copy(radial.begin(), radial.end(), out);
    return true;
}
void interacting(bool active) { interacting_now.store(active, std::memory_order_relaxed); }
void update(const Module &main, rise::Tdb &db, uintptr_t context, uintptr_t manager, uintptr_t base) {
    static thread_local bool updating = false;
    if (updating) return;
    static std::unique_ptr<Runtime> runtime;
    const auto now = now_ms();
    const int interval = interacting_now.load(std::memory_order_relaxed) ? 45 : 100;
    if (!context || !manager || now < retry_after.load() || now - last_sample.load() < interval) return;
    std::unique_lock guard(mod_lua::lua_mutex(), std::try_to_lock);
    if (!guard.owns_lock()) return;
    struct Guard { bool &flag; Guard(bool &v) : flag(v) { flag = true; } ~Guard() { flag = false; } } entered(updating);
    if (now < retry_after.load() || now - last_sample.load() < interval) return;
    last_sample.store(now);
    try {
        if (!runtime) runtime = std::make_unique<Runtime>(main, db, context, manager, base);
        auto &r = *runtime;
        auto *L = r.vm.get();
        r.frame.context = context; r.frame.manager = manager;
        unsigned result = Menu;
        if (r.state != LUA_NOREF) {
            lua_rawgeti(L, LUA_REGISTRYINDEX, r.state);
            if (lua_pcall(L, 0, 1, 0)) r.error();
            else { result = unsigned(lua_tointeger(L, -1)); lua_pop(L, 1); }
        }
        const int ride_code = rise_palamute_ride::update(L, r.palamute_ride,
                (result & (Village | CanRun)) == (Village | CanRun) && !(result & (Menu | ItemPouch)));
        if (ride_code != rise_palamute_ride::NoRequest) {
            static int64_t last_ride_log_at = 0;
            static int last_ride_log_code = -1;
            if (ride_code == 0) {
                __android_log_print(ANDROID_LOG_INFO, "RisePalamute", "Ride action invoked");
            } else if (ride_code == rise_palamute_ride::Expired) {
                __android_log_print(ANDROID_LOG_WARN, "RisePalamute", "Ride request expired before an action became available");
            } else if (ride_code == rise_palamute_ride::LuaError) {
                r.error();
            } else if (ride_code != last_ride_log_code || now - last_ride_log_at >= 1000) {
                static constexpr const char *ride_errors[] = {
                    "success", "game is not in village", "player input is blocked", "item pouch is open",
                    "ActionSlider is unavailable", "ActionSlider list is invalid", "no available ride action",
                    "multiple ride actions matched", "ActionSlider method call failed", "ride action invocation failed",
                    "ride Lua call failed"
                };
                const char *reason = ride_code >= 1 && ride_code <= 10 ? ride_errors[ride_code] : "invalid ride result";
                __android_log_print(ANDROID_LOG_WARN, "RisePalamute", "Ride request retry: %s", reason);
                last_ride_log_at = now;
                last_ride_log_code = ride_code;
            }
        }
        std::array<float, 5> geometry{};
        if ((result & HuntHud) && !(result & (Menu | ItemPouch)) && r.radial_geometry != LUA_NOREF) {
            lua_rawgeti(L, LUA_REGISTRYINDEX, r.radial_geometry);
            if (lua_pcall(L, 0, 5, 0)) r.error();
            else {
                bool valid = true;
                for (int i = 0; i < 5; ++i) {
                    geometry[i] = float(lua_tonumber(L, -5 + i));
                    valid &= lua_isnumber(L, -5 + i) && std::isfinite(geometry[i]);
                }
                lua_pop(L, 5);
                if (!valid || geometry[0] < 0 || geometry[0] > 1 || geometry[1] < 0 || geometry[1] > 1 ||
                        geometry[2] <= 0 || geometry[2] > 1 || geometry[3] <= 0 || geometry[3] > 1 ||
                        (geometry[4] != 0 && geometry[4] != 1)) geometry = {};
            }
        }
        { std::lock_guard lock(radial_mutex); radial = geometry; }
        lua_gc(L, LUA_GCSTEP, 32);
        flags.store(result);
        sampled.store(now, std::memory_order_release);
    } catch (const std::exception &e) {
        __android_log_print(ANDROID_LOG_ERROR, "RiseTouch", "%s", e.what());
        flags.store(Menu); sampled.store(0); runtime.reset(); retry_after.store(now + 1000);
    }
}
}
