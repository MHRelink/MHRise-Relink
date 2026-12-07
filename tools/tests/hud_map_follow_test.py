"""Run the production HUD scheduler and map Lua with a small host SDK."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(
        "D:/Temp/Codex/rise-hud-map-follow")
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
    stubs = {
        "android/log.h": """#pragma once
#include <cstdarg>
#include <cstdio>
#define ANDROID_LOG_ERROR 6
inline int __android_log_print(int, const char*, const char* text, ...) {
    va_list args; va_start(args,text); int n=vfprintf(stderr,text,args); va_end(args); fputc(10,stderr); return n;
}
""",
        "loader/application_lua.h": """#pragma once
#include <mutex>
namespace mod_lua { inline std::recursive_mutex& lua_mutex() {
    static std::recursive_mutex mutex; return mutex; } }
""",
        "loader/live_read.h": """#pragma once
#include <cstdint>
struct Module {};
struct lua_State;
namespace rise {
struct Tdb {};
struct ReadFrame { const Module& main; Tdb& db; uintptr_t context, manager, encoded_base; };
void open_live_read(lua_State*, ReadFrame&);
}
""",
        "loader/lua_values.h": """#pragma once
struct lua_State;
namespace mod_lua { inline void open_values(lua_State*) {} }
""",
        "loader/rise_touch.h": """#pragma once
namespace rise_touch {
enum State : unsigned { Menu=1, HuntHud=2, ItemPouch=16, Loading=64 };
inline unsigned flags=HuntHud;
inline unsigned state() { return flags; }
}
""",
    }
    for name, content in stubs.items():
        path = run / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
    harness = r'''
#include <algorithm>
#include <iostream>
#include <stdexcept>
#include <string>
#include <lua.hpp>
#include "loader/rise_touch.h"
static int allocations=0;
static bool fail_allocation=false, initially_hidden=false, initially_absent=false, rampage=false;
static lua_State* live_vm=nullptr;
static lua_State* allocate_vm() {
    ++allocations;
    return fail_allocation ? nullptr : luaL_newstate();
}
#define luaL_newstate allocate_vm
#include "@PRODUCTION@"
#undef luaL_newstate

static void require(bool ok, const char* message) {
    if (!ok) throw std::runtime_error(message);
}
static void script(const char* text) {
    if (luaL_loadstring(live_vm,text) || lua_pcall(live_vm,0,0,0))
        throw std::runtime_error(lua_tostring(live_vm,-1));
}
void rise::open_live_read(lua_State* L, ReadFrame&) {
    live_vm=L;
    lua_pushboolean(L,initially_hidden); lua_setglobal(L,"initially_hidden");
    lua_pushboolean(L,initially_absent); lua_setglobal(L,"initially_absent");
    lua_pushboolean(L,rampage); lua_setglobal(L,"rampage");
    script(R"lua(
        function object(t)
            function t:call(method,...) return assert(self[method],method)(self,...) end
            function t:get_field(name) return self[name] end
            return t
        end
        Vector3f={new=function(x,y,z) return {x=x,y=y,z=z} end}
        view=object{pos={x=10,y=20,z=3},writes=0,
            ['get_Position()']=function(s) return s.pos end,
            ['set_Position(via.vec3)']=function(s,p) s.pos=p; s.writes=s.writes+1 end,
            ['get_Parent()']=function() return nil end,
            ['get_ScreenSize()']=function() return object{w=1000,h=500} end,
            ['get_WorldMatrix()']=function() return {[0]={x=1,y=0},[1]={x=0,y=1}} end}
        frame=object{visible=not initially_hidden,
            ['get_ActualVisible()']=function(s) return s.visible end,
            ['get_Parent()']=function() return view end,
            ['get_Size()']=function() return object{w=180,h=130} end,
            ['get_ControlPoint()']=function() return 5 end,
            ['get_GlobalPosition()']=function() return {x=view.pos.x+100,y=view.pos.y+200} end}
        map=object{_view=view}
        map[rampage and 'MapBackHyakuryu' or 'MapBack']=frame
        quest=object{refMapBehavior=not initially_absent and map or nil}
        map_calls,other_calls=0,0
        sdk={get_managed_singleton=function(name)
            if name=='snow.gui.QuestUIManager' then map_calls=map_calls+1; return quest end
            other_calls=other_calls+1
        end}
    )lua");
}
static void tick() {
    static Module main; static rise::Tdb db;
    rise_hud_layout::update(main,db,1,1,0);
}
int main(int argc,char** argv) {
    try {
        const std::string mode=argc>1 ? argv[1] : "follow";
        fail_allocation=mode=="allocation"; initially_hidden=mode=="hidden" || mode=="rampage";
        initially_absent=mode=="absent"; rampage=mode=="rampage";
        rise_hud_layout::position(0,.5f,.5f);
        if (mode=="follow") rise_hud_layout::position(1,.1f,.1f);
        tick();
        if (mode=="allocation") {
            const auto retry=rise_hud_layout::next_check.load();
            tick();
            require(allocations==1 && rise_hud_layout::next_check.load()==retry,
                    "failed runtime allocation bypassed its retry delay");
            fail_allocation=false; rise_hud_layout::next_check.store(0); tick();
            require(allocations==2 && live_vm,"runtime did not recover after retry became due");
        } else {
            script(initially_absent ? "assert(view.writes==0); before=map_calls" :
                "assert(view.pos.x==400 and view.pos.y==50,'map did not move immediately to the editor center'); before=map_calls; others=other_calls");
            // Freeze the regular deadline ahead so this checks the immediate map path only.
            rise_hud_layout::next_check.fetch_add(60000);
            const auto deadline=rise_hud_layout::next_check.load();
            if (initially_absent) {
                tick(); script("assert(map_calls==before and view.writes==0,'inactive map bypassed periodic cadence')");
                require(rise_hud_layout::next_check.load()==deadline,
                        "inactive tick changed periodic deadline");
                script("quest.refMapBehavior=map"); tick();
                script("assert(map_calls==before and view.writes==0,'inactive map retried before its periodic deadline')");
                rise_hud_layout::next_check.store(0); tick();
                script("assert(view.pos.x==400 and view.pos.y==50,'map did not recover when its periodic retry became due')");
            } else if (mode=="error") {
                script("view['get_Position()']=function() error('expected test failure') end");
                tick(); tick();
                script("assert(map_calls==before+1,'map Lua failure was retried every game update')");
                script("view['get_Position()']=function(s) return s.pos end");
                rise_hud_layout::next_check.store(0); tick();
                script("assert(map_calls==before+2,'map did not recover on its periodic retry')");
            } else {
                script("view.pos={x=30,y=40,z=9}"); tick();
                script("assert(view.pos.x==400 and view.pos.y==50 and view.pos.z==9,'map did not follow unchanged frame on the next game update'); assert(map_calls==before+1 and other_calls==others,'fast map tick reapplied another HUD')");
                require(rise_hud_layout::next_check.load()==deadline,"fast map tick changed periodic deadline");
                rise_touch::flags=rise_touch::Menu;
                script("view.pos={x=0,y=0,z=9}; before=map_calls"); tick();
                script("assert(map_calls==before and view.pos.x==0,'menu bypassed periodic cadence')");
                rise_touch::flags=rise_touch::HuntHud;
                rise_hud_layout::position(0,.75f,.25f); tick();
                script("assert(view.pos.x==650 and view.pos.y==-75,'new drag position did not move the map immediately')");
            }
        }
        std::cout << "PASS production HUD map scheduler: " << mode << '\n';
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n'; return 1;
    }
}
'''
    source = run / "hud_map_follow_test.cpp"
    source.write_text(harness.replace("@PRODUCTION@",
                      (ROOT / "runtime/src/loader/rise_hud_layout.cpp").as_posix()), encoding="utf-8")
    executable = run / "hud_map_follow_test.exe"
    env = dict(os.environ, TEMP=str(run), TMP=str(run))
    subprocess.run([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8",
                    "/I", str(run), "/I", str(ROOT / "runtime/src"), "/I", str(lua),
                    str(source), str(library.resolve()), f"/Fo{run}/", f"/Fe{executable}"],
                   cwd=run, env=env, check=True)
    for mode in ("follow", "hidden", "rampage", "absent", "allocation", "error"):
        subprocess.run([str(executable), mode], cwd=run, env=env, check=True)


if __name__ == "__main__":
    main()
