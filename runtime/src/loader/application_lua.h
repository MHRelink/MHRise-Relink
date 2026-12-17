#pragma once
#include <cstdint>
#include <filesystem>
#include <mutex>
#include <string_view>
struct Module;
struct lua_State;
namespace rise {
struct Tdb;
}
namespace mod_lua {
inline constexpr char reframework_reference[] =
    "REFramework Lua compatibility (partial Android implementation); upstream reference: "
    "nightly-01466, 898a2848404dd38e103099e07f9bd23300672d5d (2026-12-03)\n";
std::recursive_mutex &lua_mutex();
void open_events(lua_State *);
bool install_app_entries(const Module &, rise::Tdb &);
#if __has_include("widescreen_fov/native.h")
bool observe_native_after(std::string_view name, void (*callback)());
#endif
void draw_ui();
// The script being loaded: what it registers is shown under its name in the MOD UI
void set_loading_script(const std::string &name);
void draw_frame();
void reset_callbacks();
void save_config();
void fire_reset(lua_State *);
size_t event_checkpoint(lua_State *);
void rollback_events(lua_State *, size_t);
class FrameGc;
void select_event_state(lua_State *, FrameGc *);
} // namespace mod_lua
