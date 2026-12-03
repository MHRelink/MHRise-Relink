#include "loader/rise_palamute_ride.h"
#include <atomic>
#include <chrono>
#include <lua.hpp>

namespace rise_palamute_ride {
namespace {
using Clock = std::chrono::steady_clock;
std::atomic<int64_t> requested_at{0};
constexpr int64_t RequestLifetimeMs = 1200;
constexpr char script[] =
#include "rise_palamute_ride.lua.h"
;

int64_t now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now().time_since_epoch()).count();
}
}

void request(bool enabled) {
    if (!enabled) {
        requested_at.store(0, std::memory_order_release);
        return;
    }
    int64_t next = now_ms(), previous = requested_at.load(std::memory_order_relaxed);
    do {
        if (previous >= next) next = previous + 1;
    } while (!requested_at.compare_exchange_weak(previous, next, std::memory_order_release, std::memory_order_relaxed));
}

int load(lua_State *vm) {
    if (luaL_loadstring(vm, script) || lua_pcall(vm, 0, 1, 0)) return LUA_NOREF;
    return luaL_ref(vm, LUA_REGISTRYINDEX);
}

int update(lua_State *vm, int function, bool can_ride) {
    const int64_t requested = requested_at.load(std::memory_order_acquire);
    if (!requested) return NoRequest;
    const int64_t now = now_ms();
    if (now >= requested && now - requested > RequestLifetimeMs) {
        auto expired = requested;
        requested_at.compare_exchange_strong(expired, 0, std::memory_order_acq_rel);
        return Expired;
    }
    if (!can_ride) return NoRequest;
    if (function == LUA_NOREF) return ScriptError;

    lua_rawgeti(vm, LUA_REGISTRYINDEX, function);
    if (lua_pcall(vm, 0, 1, 0)) {
        return LuaError;
    }
    const int result = lua_isinteger(vm, -1) ? static_cast<int>(lua_tointeger(vm, -1)) : ScriptError;
    lua_pop(vm, 1);
    if (result == 0) {
        auto completed = requested;
        requested_at.compare_exchange_strong(completed, 0, std::memory_order_acq_rel);
    }
    return result;
}
}
