#include <lua.hpp>
#include <cstdio>
#include <cstdlib>

static void run(lua_State *L, const char *code, int results = 0) {
    if (luaL_loadstring(L, code) || lua_pcall(L, 0, results, 0)) {
        fprintf(stderr, "%s\n", lua_tostring(L, -1));
        exit(1);
    }
}
int main() {
    auto *L = luaL_newstate();
    luaL_openlibs(L);
    run(L, R"lua(
        function object(t)
            function t:call(method, ...)
                local name = method:match('^[^(]+')
                return assert(self[name], 'unknown method '..method)(self, ...)
            end
            function t:get_address() return self.address end
            function t:get_field(name) return self[name] end
            return t
        end
        function collection(items)
            return object{get_Count=function() return #items end,
                get_Item=function(_,i) return items[i+1] end}
        end
        hunter = object{drawn=false, input=true,
            isWeaponOn=function(s) return s.drawn end, isInput=function(s) return s.input end}
        manager = object{findMasterPlayer=function() return hunter end}
        game = object{status=2,getStatus=function(s) return s.status end}
        gui = object{blocked=false, menu=false, hud=true, pouch={open=false}, _guiFsmManagerBehaviorList=collection({}),
            IsPlayerAllInputDisable=function(s) return s.blocked end,
            isMenuFullOpen=function(s) return s.menu end, isOpenHud=function(s) return s.hud end,
            get_refGuiItemPouchWindow=function(s) return object{isOpen=function() return s.pouch.open end} end}
        sdk = {get_managed_singleton=function(name)
            return ({['snow.player.PlayerManager']=manager, ['snow.gui.GuiManager']=gui,
                ['snow.SnowGameManager']=game})[name]
        end}
    )lua");
    run(L,
#include "loader/rise_game_state.lua.h"
        , 1);
    lua_setglobal(L, "read_state");
    run(L, R"lua(
        assert(read_state()==6)
        hunter.drawn=true; assert(read_state()==2) -- Keep HUD touch active, but never synthesize run while drawn.
        hunter.drawn=false; assert(read_state()==6)
        hunter.drawn=true; assert(read_state()==2) -- Drawing again clears CAN_RUN after resuming.
        gui.menu=true; assert(read_state()==1)
        gui.menu=false; gui.pouch.open=true; assert(read_state()==16); gui.pouch.open=false
        gui.menu=true; assert(read_state()==1)
        gui.menu=false; gui.blocked=true; assert(read_state()==1)
        gui.blocked=false; hunter.input=false; assert(read_state()==0)
        hunter.input=true; hunter.drawn=false; gui.hud=false; assert(read_state()==4)
        hunter.input=false; assert(read_state()==0)
        hunter.input=true; gui.hud=true; hunter.drawn=false
        local view=object{visible=true,get_ActualVisible=function(s) return s.visible end}
        local behavior=object{view_root=view,isOpen=function() return true end,
            get_pauseSelfUpdate=function() return false end}
        local fsm=object{isOpenFsmGUI=function() return true end,
            get_pauseSelfUpdate=function() return false end, getGuiFsmBehavior=function() return behavior end}
        gui._guiFsmManagerBehaviorList=collection({fsm})
        assert(read_state()==1) -- An open visible game page is a menu even outside isMenuFullOpen().
        view.visible=false
        assert(read_state()==6) -- Hidden GUI roots do not block hunt input.
        gui._guiFsmManagerBehaviorList=collection({})
        game.status=1; assert(read_state()==38) -- Village is independent of HUD visibility.
        gui.hud=false; assert(read_state()==36)
        hunter.drawn=true; assert(read_state()==32)
        gui.menu=true; assert(read_state()==1) -- Never expose village ride permission in menus.
        gui.menu=false; hunter.input=false; assert(read_state()==0)
        hunter.input=true; game.status=3; assert(read_state()==0) -- Results are not a village.
        game.getStatus=function() error('unavailable game status') end
        assert(read_state()==0) -- Missing status fails closed without breaking ordinary touch state.
        game.getStatus=function(s) return s.status end
        game.status=2; hunter.drawn=false; gui.hud=true
        local saved_hunter=hunter
        hunter=nil; assert(read_state()==65) -- Loading has its own bit; real menus above remain MENU only.
        hunter=saved_hunter; assert(read_state()==6)
    )lua");
    run(L,
#include "loader/rise_hud_transform.lua.h"
        , 1);
    lua_setglobal(L, "create_hud_transform");
    run(L, R"lua(
        function hudObject(t)
            function t:call(method, ...)
                return assert(self[method:match('^[^(]+')], method)(self, ...)
            end
            function t:get_address() return self.address end
            function t:get_field(name) return self[name] end
            return t
        end
        Vector3f = {new=function(x,y,z) return {x=x,y=y,z=z} end}
        function makeView(address)
            return hudObject{address=address, pos={x=10,y=20,z=3}, writes=0,
                size=hudObject{w=1000,h=500},
                get_Position=function(s) return s.pos end,
                get_ScreenSize=function(s) return s.size end,
                set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end}
        end
        mapView, itemView, actionView, scrollView, radialView, shortcutView = makeView(1), makeView(2), makeView(11), makeView(8), makeView(9), makeView(10)
        actionView.size=hudObject{w=500,h=200}
        actionView.pos={x=50,y=60,z=3}
        quest = hudObject{refMapBehavior=hudObject{_view=mapView}}
        wirebugView = makeView(6)
        currentItemView=itemView
        itemPanel = hudObject{address=12, pos={x=10,y=20,z=3}, writes=0,
            get_Position=function(s) return s.pos end,
            set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end,
            get_Component=function() return hudObject{get_View=function() return currentItemView end} end}
        actionPanel = hudObject{address=3, pos={x=10,y=20,z=3}, writes=0,
            get_Position=function(s) return s.pos end,
            set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end,
            get_Component=function() return hudObject{get_View=function() return actionView end} end}
        slider = hudObject{_ItemPanel=itemPanel, _ActionPanel=actionPanel}
        gui.guiHudItemActionSliderUIObject = hudObject{getComponent=function(_,t)
            assert(t=='snow.gui.GuiHud_ItemActionSlider')
            return slider
        end}
        function makeScrollPanel(address, x, y, parent)
            return hudObject{address=address, pos={x=x,y=y,z=3}, writes=0, parent=parent,
                get_Position=function(s) return s.pos end,
                set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end,
                get_Component=function() return hudObject{get_View=function() return scrollView end} end}
        end
        function screenPosition(node)
            local x,y=0,0
            while node do x=x+node.pos.x; y=y+node.pos.y; node=node.parent end
            return x,y
        end
        scrollPanels = {}
        scrollPanels[2]=makeScrollPanel(14,540,250,scrollView)
        scrollPanels[6]=makeScrollPanel(18,-20,10,scrollPanels[2])
        scrollPanels[1]=makeScrollPanel(7,2,3,scrollPanels[6])
        scrollPanels[3]=makeScrollPanel(15,50,60,scrollPanels[2])
        scrollPanels[4]=makeScrollPanel(16,20,20,scrollPanels[3])
        scrollPanels[5]=makeScrollPanel(17,90,100,scrollView)
        scrollPanels[7]=makeScrollPanel(19,1,1,scrollPanels[6]) -- Unexposed diamond decoration must move too.
        greenRView=makeView(20)
        gui.get_refGuiHud_WeaponTechniqueMySet=function()
            return hudObject{pnl_scrollicon=scrollPanels[1], pnl_WeaponTechniqueMyset=scrollPanels[2],
                pnl_ActionCommand1=scrollPanels[3], pnl_ActionCommand2=scrollPanels[4],
                pnl_ActionCommand3=scrollPanels[5], pnl_Button=scrollPanels[6]}
        end
        gui.get_refGuiHud_HunterWire=function() return hudObject{root_HunterWire=wirebugView} end
        radialPanel = hudObject{address=11, pos={x=10,y=20,z=3}, writes=0,
            get_Position=function(s) return s.pos end,
            get_ScreenSize=function(s) return s.size end,
            set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end,
            get_Component=function() return hudObject{get_View=function() return radialView end} end}
        shortcutPanel = hudObject{address=12, pos={x=10,y=20,z=3}, writes=0,
            get_Position=function(s) return s.pos end,
            get_ScreenSize=function(s) return s.size end,
            set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end,
            get_Component=function() return hudObject{get_View=function() return shortcutView end} end}
        gui.get_refGuiQuestHudCustomShortCircle=function()
            return hudObject{_CustomShortCirclePanel=radialPanel, _CustomShortPalette=shortcutPanel}
        end
        local previous = sdk.get_managed_singleton
        sdk.get_managed_singleton=function(n)
            if n=='snow.gui.QuestUIManager' then return quest end
            return previous(n)
        end
        sdk.typeof=function(n) return n end
    )lua");
    run(L,
#include "loader/rise_map_layout.lua.h"
        , 1);
    lua_setglobal(L, "move_map");
    run(L,
#include "loader/rise_item_layout.lua.h"
        , 1);
    lua_setglobal(L, "move_items");
    run(L,
#include "loader/rise_wirebug_layout.lua.h"
        , 1);
    lua_setglobal(L, "move_wirebug");
    run(L,
#include "loader/rise_weapon_scroll_layout.lua.h"
        , 1);
    lua_setglobal(L, "move_weapon_scroll");
    run(L,
#include "loader/rise_radial_layout.lua.h"
        , 1);
    lua_setglobal(L, "move_radial");
    run(L,
#include "loader/rise_shortcut_layout.lua.h"
        , 1);
    lua_setglobal(L, "move_shortcut");
    run(L, R"lua(
        local scrollStarts={}
        for i,panel in ipairs(scrollPanels) do scrollStarts[i]={screenPosition(panel)} end
        local function assertScrollGroup(dx,dy)
            for i,panel in ipairs(scrollPanels) do
                local x,y=screenPosition(panel)
                assert(x==scrollStarts[i][1]+dx and y==scrollStarts[i][2]+dy,
                    'scroll HUD member '..i..' drifted relative to the View')
                assert(panel.writes==0) -- Only the View moves; child positions stay local.
            end
            local iconX,iconY=screenPosition(scrollPanels[1])
            local baseX,baseY=screenPosition(scrollPanels[6])
            assert(iconX-baseX==2 and iconY-baseY==3)
            assert(greenRView.pos.x==10 and greenRView.pos.y==20 and greenRView.writes==0)
        end
        local actionStartX,actionStartY=actionPanel.pos.x,actionPanel.pos.y
        assert(not move_weapon_scroll(0,0) and scrollView.writes==0)
        assertScrollGroup(0,0)
        assert(not move_map(0,0) and mapView.writes==0)
        assert(move_map(.1,.2) and mapView.pos.x==110 and mapView.pos.y==120 and mapView.pos.z==3)
        assert(itemView.writes==0) -- Separate transform state.
        for i=1,100 do assert(move_map(.1,.2)) end
        assert(mapView.writes==1 and mapView.pos.x==110) -- Never accumulates offsets.
        assert(move_items(-.2,-.1) and itemView.pos.x==-190 and itemView.pos.y==-30 and
            itemPanel.pos.x==10 and itemPanel.pos.y==20 and actionPanel.pos.x==actionStartX and actionPanel.pos.y==actionStartY,
            'the pouch handle applies one transform to the item View and leaves the action prompt fixed')
        for i=1,100 do assert(move_items(-.2,-.1)) end
        assert(itemPanel.writes==0 and itemView.writes==1 and actionPanel.writes==0 and
            itemView.pos.x==-190 and itemView.pos.y==-30,
            'reapplying the same offset does not accumulate drift')
        assert(not move_items(0,0) and itemView.pos.x==10 and itemView.pos.y==20 and
            itemPanel.pos.x==10 and itemPanel.pos.y==20 and actionPanel.pos.x==actionStartX and actionPanel.pos.y==actionStartY,
            'resetting the pouch handle restores the item View and leaves the action prompt fixed')
        local sliderUi = gui.guiHudItemActionSliderUIObject
        gui.guiHudItemActionSliderUIObject=nil
        assert(not move_items(-.2,-.1)) -- Keep the item layout baseline while its UI is temporarily absent.
        gui.guiHudItemActionSliderUIObject=sliderUi
        assert(move_items(-.2,-.1) and itemView.pos.x==-190 and itemView.pos.y==-30)
        itemView.pos={x=-150,y=-10,z=3} -- Game relayout must not move the editor-selected View.
        assert(move_items(-.2,-.1) and itemView.pos.x==-190 and itemView.pos.y==-30)
        currentItemView=makeView(22) -- A recreated View keeps the editor-selected screen position.
        assert(move_items(-.2,-.1) and currentItemView.pos.x==-190 and currentItemView.pos.y==-30 and
            itemPanel.pos.x==10 and itemPanel.pos.y==20)
        assert(not move_items(0,0) and currentItemView.pos.x==10 and currentItemView.pos.y==20 and
            itemPanel.pos.x==10 and itemPanel.pos.y==20 and
            actionPanel.pos.x==actionStartX and actionPanel.pos.y==actionStartY)
        assert(mapView.pos.x==110)
        assert(move_wirebug(.1,.2) and wirebugView.pos.x==110 and wirebugView.pos.y==120)
        for i=1,100 do assert(move_wirebug(.1,.2)) end
        assert(wirebugView.writes==1)
        assert(move_weapon_scroll(-.1,.05))
        assertScrollGroup(-100,25)
        assert(scrollView.writes==1)
        assert(move_weapon_scroll(.2,-.1))
        assertScrollGroup(200,-50)
        for i=1,100 do assert(move_weapon_scroll(.2,-.1)) end
        assertScrollGroup(200,-50)
        assert(scrollView.writes==2)
        local previousScrollView=scrollView
        scrollView=nil
        assert(not move_weapon_scroll(.2,-.1))
        scrollView=previousScrollView
        assert(move_weapon_scroll(.2,-.1) and scrollView.writes==2)
        assertScrollGroup(200,-50)
        scrollView=makeView(24)
        scrollView.pos={x=300,y=400,z=3}
        scrollPanels[2].parent=scrollView
        scrollPanels[5].parent=scrollView
        assert(move_weapon_scroll(.2,-.1) and scrollView.writes==1)
        assertScrollGroup(200,-50)
        assert(itemPanel.writes==0 and itemView.writes>0 and currentItemView.writes>0 and actionPanel.writes==0 and
            actionView.writes==0 and
            radialView.writes==0 and shortcutView.writes==0)
        assert(move_radial(.1,.2) and radialPanel.pos.x==110 and radialPanel.pos.y==120)
        assert(move_shortcut(-.2,-.1) and shortcutPanel.pos.x==-190 and shortcutPanel.pos.y==-30)
        assert(radialPanel.pos.x==110 and radialPanel.pos.y==120) -- Independent radial transform.
        assert(shortcutPanel.pos.x==-190 and shortcutPanel.pos.y==-30) -- Independent shortcut transform.
        assert(mapView.pos.x==110 and wirebugView.pos.x==110)
        assert(actionPanel.pos.x==10 and actionPanel.pos.y==20)
        mapView.pos={x=30,y=40,z=5} -- Game relayout supplies a new base.
        assert(move_map(.1,.2) and mapView.pos.x==130 and mapView.pos.y==140)
        assert(not move_map(0,0) and mapView.pos.x==30 and mapView.pos.y==40 and mapView.pos.z==5)
        assert(not move_map(0,0) and mapView.writes==3)
        mapView=makeView(3); quest.refMapBehavior._view=mapView
        assert(move_map(.1,0) and mapView.pos.x==110)
        quest.refMapBehavior=nil; assert(not move_map(.1,0))
        mapView=makeView(4); quest.refMapBehavior=hudObject{_view=mapView}
        assert(move_map(.2,0) and mapView.pos.x==210)
        local writes=mapView.writes
        mapView.size.w=0/0; assert(move_map(.2,0) and mapView.writes==writes)
        mapView.size.w=1000; assert(move_map(0/0,0) and mapView.writes==writes)
        mapView.pos.x=math.huge; assert(move_map(.2,0) and mapView.writes==writes)
        mapView.pos={x=210,y=20,z=3}
        assert(not move_items(0,0))
        assert(move_items(.1,.2) and currentItemView.pos.x==110 and currentItemView.pos.y==120 and
            actionPanel.pos.x==actionStartX and actionPanel.pos.y==actionStartY,
            'the item View moves independently from the action prompt')
        assert(not move_items(0,0) and currentItemView.pos.x==10 and currentItemView.pos.y==20 and
            actionPanel.pos.x==actionStartX and actionPanel.pos.y==actionStartY,
            'resetting the item View leaves the action prompt fixed')
        gui.guiHudItemActionSliderUIObject=nil
        assert(not move_items(.1,0))
        assert(not move_map(0,0) and mapView.pos.x==10)
        itemView=makeView(5)
        gui.guiHudItemActionSliderUIObject=hudObject{getComponent=function() error('action slider unavailable') end}
        assert(not pcall(move_items,.1,0))
        assert(move_map(.1,0) and mapView.pos.x==110) -- Item failure cannot block map.
        local scrollOk, scrollActive=pcall(move_weapon_scroll,0,0)
        assert(scrollOk and not scrollActive)
        assertScrollGroup(0,0)
        assert(scrollView.pos.x==10 and scrollView.pos.y==20 and scrollView.writes==2)
        assert(not move_wirebug(0,0) and wirebugView.pos.x==10 and wirebugView.pos.y==20)
        assert(not move_radial(0,0) and radialPanel.pos.x==10 and radialPanel.pos.y==20)
        assert(not move_shortcut(0,0) and shortcutPanel.pos.x==10 and shortcutPanel.pos.y==20)
    )lua");
    lua_close(L);
    puts("rise_touch_test OK");
}
