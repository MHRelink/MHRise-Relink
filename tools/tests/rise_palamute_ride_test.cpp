#include <lua.hpp>
#include "loader/rise_palamute_ride.h"
#include <cstdio>
#include <cstdlib>

static void run(lua_State *L, const char *code, int results = 0) {
    if (luaL_loadstring(L, code) || lua_pcall(L, 0, results, 0)) {
        std::fprintf(stderr, "%s\n", lua_tostring(L, -1));
        std::exit(1);
    }
}

int main() {
    auto *L = luaL_newstate();
    luaL_openlibs(L);
    run(L, R"lua(
        local function object(t)
            function t:call(method, ...)
                return assert(self[method:match('^[^(]+')], method)(self, ...)
            end
            return t
        end
        hunter = object{input=true,drawn=false,
            isInput=function(s) return s.input end,isWeaponOn=function(s) return s.drawn end}
        local manager = object{findMasterPlayer=function() return hunter end}
        game = object{status=1,getStatus=function(s) return s.status end}
        gui = object{blocked=false,menu=false,pouchOpen=false,
            IsPlayerAllInputDisable=function(s) return s.blocked end,
            isMenuFullOpen=function(s) return s.menu end,
            get_refGuiItemPouchWindow=function(s)
                return object{isOpen=function() return s.pouchOpen end}
            end}
        invoked = 0
        function action(ride, enabled)
            return object{
                isRideDog=function(_, player) assert(player==hunter); return ride end,
                canInvokeShortcut=function() return enabled end,
                invokeShortcut=function() invoked=invoked+1 end}
        end
        target=action(true,true)
        items={action(false,true),target,action(true,false)}
        list=object{get_Count=function() return #items end,
            get_Item=function(_,i) return items[i+1] end}
        local slider=object{getActionList=function(_,cycle) assert(cycle==7); return list end}
        system=object{getActionSliderSystem=function() return slider end}
        enum={get_field=function(_,name)
            assert(name=='Lobby'); return {get_data=function(_,receiver) assert(receiver==nil); return 7 end}
        end}
        sdk={get_managed_singleton=function(name)
            return ({['snow.player.PlayerManager']=manager,['snow.SnowGameManager']=game,
                ['snow.gui.GuiManager']=gui,['snow.data.SystemDataManager']=system})[name]
        end, find_type_definition=function(name)
            assert(name=='snow.data.ActionSlider.SycleTypes'); return enum
        end}
    )lua");
    run(L,
#include "loader/rise_palamute_ride.lua.h"
        , 1);
    lua_setglobal(L, "ride");
    run(L, R"lua(
        assert(ride()==0 and invoked==1) -- Dispatch the dedicated game action, with no synthetic A.
        game.status=2; assert(ride()==1 and invoked==1); game.status=1
        hunter.input=false; assert(ride()==2); hunter.input=true
        hunter.drawn=true; assert(ride()==2); hunter.drawn=false
        gui.blocked=true; assert(ride()==2); gui.blocked=false
        gui.menu=true; assert(ride()==2); gui.menu=false
        gui.pouchOpen=true; assert(ride()==3); gui.pouchOpen=false
        local savedSystem=system; system=nil; assert(ride()==4); system=savedSystem
        local savedEnum=enum; enum=nil; assert(ride()==4); enum=savedEnum
        items={}; assert(ride()==6)
        items={action(false,true),action(true,false)}; assert(ride()==6)
        items={target,action(true,true)}; assert(ride()==7 and invoked==1) -- Ambiguous targets cannot execute.
        items={target}
        list.get_Count=function() return 257 end; assert(ride()==5)
        list.get_Count=function() return 0/0 end; assert(ride()==5)
        list.get_Count=function() return 1.5 end; assert(ride()==5)
        list.get_Count=function() return #items end
        target.canInvokeShortcut=function() error('temporarily unavailable') end
        assert(ride()==8 and invoked==1)
        target.canInvokeShortcut=function() return true end
        target.invokeShortcut=function() error('action refused') end
        assert(ride()==9 and invoked==1)
        target.invokeShortcut=function() invoked=invoked+1 end
        assert(ride()==0 and invoked==2) -- Previous failures leave no retained selection or pending retry.
    )lua");
    run(L, "return function() return 6 end", 1);
    const int unavailable = luaL_ref(L, LUA_REGISTRYINDEX);
    run(L, "return function() return 0 end", 1);
    const int success = luaL_ref(L, LUA_REGISTRYINDEX);
    rise_palamute_ride::request(true);
    if (rise_palamute_ride::update(L, unavailable, true) != 6 ||
            rise_palamute_ride::update(L, unavailable, true) != 6 ||
            rise_palamute_ride::update(L, success, true) != 0 ||
            rise_palamute_ride::update(L, success, true) != rise_palamute_ride::NoRequest) {
        std::fprintf(stderr, "dedicated ride request must retry until one successful invocation\n");
        std::exit(1);
    }
    rise_palamute_ride::request(true);
    if (rise_palamute_ride::update(L, success, false) != rise_palamute_ride::NoRequest) {
        std::fprintf(stderr, "ride request must wait for a rideable village state\n");
        std::exit(1);
    }
    rise_palamute_ride::request(false);
    if (rise_palamute_ride::update(L, success, true) != rise_palamute_ride::NoRequest) {
        std::fprintf(stderr, "cancelled ride request must not execute later\n");
        std::exit(1);
    }
    lua_close(L);
    std::puts("rise_palamute_ride_test OK");
}
