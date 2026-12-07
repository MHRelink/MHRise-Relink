"""Run the production Lua event dispatcher without game-memory hook installation."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(
        "D:/Temp/Codex/rise-lua-events")
    library = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(
        "D:/Temp/Codex/hud-map-fix-tests/lua-host.lib")
    if os.name == "nt" and output.resolve().drive.upper() != "D:":
        raise SystemExit("Test output must stay on D:.")
    lua = next((ROOT / "build" / build / "_deps/lua54-src/src"
                for build in ("android-release-Ninja", "android-release")
                if (ROOT / "build" / build / "_deps/lua54-src/src/lua.hpp").is_file()), None)
    compiler = shutil.which("cl.exe")
    if not compiler or lua is None or not library.is_file():
        raise SystemExit("Existing MSVC, configured Lua headers and host Lua library are required.")
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    production_path = ROOT / "runtime/src/loader/application_lua.cpp"
    production = production_path.read_text(encoding="utf-8")
    # Keep the real event functions verbatim; only game-memory installation needs Android.
    events = production[production.index("namespace mod_lua {"):production.index("bool install_app_entries(")]
    (run / "application_events.cpp").write_text(events + "} // namespace mod_lua\n", encoding="utf-8")
    harness = r'''
#include <array>
#include <atomic>
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <string_view>
#include <vector>
#include <lua.hpp>
#include "loader/application_lua.h"
#include "loader/lua_frame_gc.h"
#include "loader/lua_mod_hooks.h"
#include "loader/mod_ui.h"
#define ANDROID_LOG_ERROR 6
#define __ATOMIC_RELEASE 3
template<class T> void __atomic_store_n(T* slot, T value, int) {
    std::atomic_ref<T>(*slot).store(value, std::memory_order_release);
}
#include "application_events.cpp"

static bool visible = true;
static int errors = 0;
void mod_lua::FrameGc::start(lua_State*) {}
void mod_lua::FrameGc::end_frame(lua_State*) {}
void mod_lua::service_ui_frame() {}
int mod_lua::call_ui_callback(lua_State* L, const char*) { return lua_pcall(L, 0, 0, 0); }
bool mod_lua::script_section(const char*) { return true; }
bool mod_lua::ui_visible() { return visible; }
void mod_lua::log_message(int, const char* message) { std::fprintf(stderr, "%s\n", message); }
void mod_lua::script_error(const std::string&) { ++errors; }
void mod_lua::script_error_over(const std::string&) {}

static void script(lua_State* L, const char* text) {
    const int top = lua_gettop(L);
    if (luaL_dostring(L, text) != LUA_OK) {
        std::fprintf(stderr, "%s\n", lua_tostring(L, -1));
        std::exit(1);
    }
    assert(lua_gettop(L) == top);
}
static lua_State* state() {
    auto* L = luaL_newstate();
    assert(L);
    luaL_openlibs(L);
    mod_lua::open_events(L);
    mod_lua::select_event_state(L, nullptr);
    return L;
}

int main() {
    auto* L = state();
    mod_lua::Fn slot = [](void* L) { script(static_cast<lua_State*>(L), "table.insert(order, 'original')"); };
    mod_lua::entries[0] = {"TestEntry", &slot, slot};
    script(L, R"lua(
        order, frames, ui, resets, saves, depth, repeats = {}, 0, 0, 0, 0, 0, 0
        assert(reframework:get_game_name() == 'mhrise')
        assert(reframework:is_drawing_ui())
        assert(not pcall(re.on_frame, 42))
        assert(not pcall(re.on_application_entry, 'MissingEntry', function() end))
        re.on_pre_application_entry('TestEntry', function() table.insert(order, 'before') end)
        re.on_application_entry('TestEntry', function() table.insert(order, 'after') end)
        re.on_draw_ui(function() ui = ui + 1 end)
        re.on_script_reset(function() resets = resets + 1 end)
        re.on_frame(function()
            frames = frames + 1
            table.insert(order, 'frame')
            if request_on_frame then request_on_frame = false; reframework:save_config() end
        end)
        re.on_config_save(function()
            depth = depth + 1
            assert(depth == 1, 'save_config recursed into its own callback')
            saves = saves + 1
            table.insert(order, 'config')
            if repeats > 0 then
                repeats = repeats - 1
                reframework:save_config()
                reframework:save_config()
            end
            depth = depth - 1
        end)
    )lua");
    slot(L);
    mod_lua::draw_ui();
    mod_lua::reset_callbacks();
    script(L, "assert(table.concat(order, ',') == 'before,original,after'); assert(ui == 1 and resets == 1)");
    visible = false;
    script(L, "assert(not reframework:is_drawing_ui())");

    // Reopening the API preserves callbacks; rolling back removes just newer registrations.
    const auto checkpoint = mod_lua::event_checkpoint(L);
    script(L, "re.on_frame(function() error('rolled-back callback ran') end)");
    mod_lua::rollback_events(L, checkpoint);
    mod_lua::open_events(L);
    assert(mod_lua::event_checkpoint(L) == checkpoint);
    script(L, R"lua(
        order = {}
        reframework:save_config()
        reframework.save_config()
        reframework:save_config()
        assert(saves == 0, 'save request ran synchronously')
    )lua");
    mod_lua::draw_frame();
    script(L, "assert(saves == 1 and frames == 1); assert(table.concat(order, ',') == 'frame,config')");
    mod_lua::draw_frame();
    script(L, "assert(saves == 1 and frames == 2, 'coalesced request ran more than once')");

    // An immediate native save consumes any queued request.
    script(L, "reframework:save_config(); reframework:save_config()");
    mod_lua::save_config();
    script(L, "assert(saves == 2)");
    mod_lua::draw_frame();
    script(L, "assert(saves == 2, 'native save left a duplicate request')");

    // Requests from on_frame are served after frame callbacks in the same frame.
    script(L, "order = {}; request_on_frame = true");
    mod_lua::draw_frame();
    script(L, "assert(saves == 3); assert(table.concat(order, ',') == 'frame,config')");

    // Requests made while saving wait for another frame, including a native save callback.
    script(L, "repeats = 2");
    mod_lua::save_config();
    script(L, "assert(saves == 4 and repeats == 1)");
    mod_lua::draw_frame();
    script(L, "assert(saves == 5 and repeats == 0)");
    mod_lua::draw_frame();
    script(L, "assert(saves == 6)");
    mod_lua::draw_frame();
    script(L, "assert(saves == 6, 'callback requests failed to coalesce')");

    // Reloading cannot transfer a pending save or callbacks into the replacement state.
    script(L, "reframework:save_config()");
    auto* replacement = state();
    script(replacement, "saves = 0; re.on_config_save(function() saves = saves + 1 end)");
    mod_lua::draw_frame();
    script(replacement, "assert(saves == 0, 'old state leaked its queued save')");
    script(L, "assert(saves == 6, 'inactive state received callbacks')");
    script(replacement, "reframework:save_config(); assert(saves == 0)");
    mod_lua::draw_frame();
    script(replacement, "assert(saves == 1)");
    script(L, "assert(saves == 6, 'new state request invoked old callbacks')");
    assert(lua_gettop(L) == 0 && lua_gettop(replacement) == 0);
    lua_close(L);
    mod_lua::select_event_state(nullptr, nullptr);
    lua_close(replacement);
    mod_lua::draw_frame();
    mod_lua::save_config();
    mod_lua::reset_callbacks();
    assert(errors == 0);
    std::puts("PASS production Lua events: deferred/coalesced saves, callback reentry, reload isolation, existing registration");
}
'''
    source = run / "lua_events_test.cpp"
    source.write_text(harness, encoding="utf-8")
    executable = run / "lua_events_test.exe"
    env = dict(os.environ, TEMP=str(run), TMP=str(run))
    subprocess.run([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8",
                    "/I", str(ROOT / "runtime/src"), "/I", str(lua),
                    str(source), str(library.resolve()), f"/Fo{run}/", f"/Fe{executable}"],
                   cwd=run, env=env, check=True)
    subprocess.run([str(executable)], cwd=run, env=env, check=True)


if __name__ == "__main__":
    main()
