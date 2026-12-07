#include <lua.hpp>
#include <cstdio>
#include <cstdlib>
#include "loader/rise_touch.h"

static_assert(rise_touch::wirebug_state_active(rise_touch::HuntHud));
static_assert(rise_touch::wirebug_state_active(rise_touch::Village));
static_assert(rise_touch::wirebug_state_active(rise_touch::Village | rise_touch::CanRun));
static_assert(!rise_touch::wirebug_state_active(rise_touch::Menu | rise_touch::Village));
static_assert(!rise_touch::wirebug_state_active(rise_touch::ItemPouch | rise_touch::Village));
static_assert(!rise_touch::wirebug_state_active(rise_touch::Loading | rise_touch::HuntHud));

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
                get_Parent=function(s) return s.parent end,
                get_WorldMatrix=function(s)
                    local p=s.parent and s.parent:call('get_WorldMatrix()') or
                        {[0]={x=1,y=0},[1]={x=0,y=1},[3]={x=0,y=0}}
                    local sx,sy=s.scaleX or 1,s.scaleY or 1
                    return {[0]={x=p[0].x*sx,y=p[0].y*sx},[1]={x=p[1].x*sy,y=p[1].y*sy},
                        [3]={x=p[3].x+p[0].x*s.pos.x+p[1].x*s.pos.y,
                            y=p[3].y+p[0].y*s.pos.x+p[1].y*s.pos.y}}
                end,
                get_ScreenSize=function(s) return s.size end,
                set_Position=function(s,p) s.pos=p; s.writes=s.writes+1 end}
        end
        function makeMapFrame(parent)
            return hudObject{parent=parent,visible=true,pos={x=40,y=280,z=0},
                size=hudObject{w=180,h=130},anchor=0,writes=0,
                get_Parent=function(s) return s.parent end,
                get_ActualVisible=function(s) return s.visible end,
                get_Size=function(s) return s.size end,
                get_ControlPoint=function(s) return s.anchor end,
                get_GlobalPosition=function(s)
                    local m=s.parent:call('get_WorldMatrix()')
                    return {x=m[3].x+m[0].x*s.pos.x+m[1].x*s.pos.y,
                        y=m[3].y+m[0].y*s.pos.x+m[1].y*s.pos.y}
                end}
        end
        function mapCenter(frame)
            local p=frame:call('get_GlobalPosition()')
            local m=frame.parent:call('get_WorldMatrix()')
            local x=(1-frame.anchor%4)*frame.size.w/2
            local y=(1-frame.anchor//4)*frame.size.h/2
            return p.x+m[0].x*x+m[1].x*y,p.y+m[0].y*x+m[1].y*y
        end
        function assertMapAt(x,y,frame)
            frame=frame or quest.refMapBehavior.MapBack
            local cx,cy=mapCenter(frame)
            assert(math.abs(cx-x*mapView.size.w)<.01 and math.abs(cy-y*mapView.size.h)<.01,
                'map frame center differs from the editor handle')
            assert(frame.writes==0,'the map frame and its child layout must stay untouched')
        end
        mapView, itemView, actionView, scrollView, radialView, shortcutView = makeView(1), makeView(2), makeView(11), makeView(8), makeView(9), makeView(10)
        actionView.size=hudObject{w=500,h=200}
        actionView.pos={x=50,y=60,z=3}
        quest = hudObject{refMapBehavior=hudObject{_view=mapView,MapBack=makeMapFrame(mapView)}}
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
        assert(move_map(.13,.78) and mapView.pos.x==0 and mapView.pos.y==45 and mapView.pos.z==3)
        assertMapAt(.13,.78) -- The home handle is also absolute, even when the game's layout starts elsewhere.
        assert(move_map(.1,.2) and mapView.pos.x==-30 and mapView.pos.y==-245 and mapView.pos.z==3)
        assertMapAt(.1,.2)
        assert(itemView.writes==0) -- Separate transform state.
        for i=1,100 do assert(move_map(.1,.2)) end
        assert(mapView.writes==2 and mapView.pos.x==-30) -- Never accumulates offsets.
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
        assertMapAt(.1,.2)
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
        assertMapAt(.1,.2)
        assert(wirebugView.pos.x==110)
        assert(actionPanel.pos.x==10 and actionPanel.pos.y==20)
        mapView.pos={x=30,y=40,z=5} -- Game relayout cannot replace the editor-selected map center.
        assert(move_map(.1,.2) and mapView.pos.x==-30 and mapView.pos.y==-245 and mapView.pos.z==5)
        assertMapAt(.1,.2)
        assert(move_map(.13,.78)) -- Reset returns to the same absolute home as the editor.
        assertMapAt(.13,.78)
        local writes=mapView.writes
        assert(move_map(.13,.78) and mapView.writes==writes)
        mapView=makeView(3); quest.refMapBehavior._view=mapView
        quest.refMapBehavior.MapBack=makeMapFrame(mapView)
        assert(move_map(.1,.2)); assertMapAt(.1,.2)
        quest.refMapBehavior=nil; assert(move_map(.1,.2))
        mapView=makeView(4); quest.refMapBehavior=hudObject{_view=mapView,MapBack=makeMapFrame(mapView)}
        assert(move_map(.2,.3)); assertMapAt(.2,.3)
        -- Screen ratios, rebuilt layouts and scaled parents all use measured geometry.
        for _,size in ipairs({{1280,960},{1440,900},{1280,720},{1680,720},{3200,1440}}) do
            mapView.size.w,mapView.size.h=size[1],size[2]
            mapView.pos={x=30,y=40,z=3}
            assert(move_map(.83,.27)); assertMapAt(.83,.27)
            local previousX,previousY=.13,.78
            assert(move_map(previousX,previousY)); assertMapAt(previousX,previousY)
            for step=1,60 do
                local beforeX,beforeY=mapCenter(quest.refMapBehavior.MapBack)
                local x,y=.13+.7*step/60,.78-.51*step/60
                assert(move_map(x,y)); assertMapAt(x,y)
                local afterX,afterY=mapCenter(quest.refMapBehavior.MapBack)
                assert(math.abs(afterX-beforeX-(x-previousX)*size[1])<.01 and
                    math.abs(afterY-beforeY-(y-previousY)*size[2])<.01,
                    'the real map must follow every drag step by the same screen delta as the frame')
                previousX,previousY=x,y
            end
            -- Release keeps the selected center even when the game rebuilds its position every frame.
            for step=1,30 do
                mapView.pos={x=30+step,y=40-step,z=3}
                assert(move_map(previousX,previousY)); assertMapAt(previousX,previousY)
            end
            local settledWrites=mapView.writes
            for step=1,30 do
                assert(move_map(previousX,previousY)); assertMapAt(previousX,previousY)
            end
            assert(mapView.writes==settledWrites,'a fixed map must not accumulate movement or redundant writes')
        end
        local parent=makeView(30)
        parent.scaleX,parent.scaleY=2,.5
        mapView.parent=parent
        mapView.scaleX,mapView.scaleY=.75,1.5
        quest.refMapBehavior.MapBack.anchor=10 -- Bottom-right control point.
        assert(move_map(.76,.44)); assertMapAt(.76,.44)
        local parentMatrix=parent.get_WorldMatrix
        parent.get_WorldMatrix=function()
            return {[0]={x=0,y=2},[1]={x=-.5,y=0},[3]={x=30,y=40}}
        end
        for _,anchor in ipairs({0,1,2,4,5,6,8,9,10}) do
            quest.refMapBehavior.MapBack.anchor=anchor
            assert(move_map(.64,.36)); assertMapAt(.64,.36)
        end
        parent.get_WorldMatrix=parentMatrix
        local frame=quest.refMapBehavior.MapBack
        frame.visible=false
        assert(move_map(.7,.4)); assertMapAt(.7,.4) -- MAP_DEFAULT hides MapBack while the map remains active.
        mapView.pos={x=30,y=40,z=3}
        assert(move_map(.7,.4)); assertMapAt(.7,.4)
        local rampage=makeMapFrame(mapView)
        rampage.anchor=5
        quest.refMapBehavior.MapBackHyakuryu=rampage
        assert(move_map(.7,.4)); assertMapAt(.7,.4)
        quest.refMapBehavior.MapBack=nil
        assert(move_map(.6,.5)); assertMapAt(.6,.5,rampage)
        rampage.visible=false
        assert(move_map(.5,.5)); assertMapAt(.5,.5,rampage)
        mapView.pos={x=30,y=40,z=3}
        assert(move_map(.5,.5)); assertMapAt(.5,.5,rampage)
        quest.refMapBehavior.MapBack=frame
        assert(move_map(.5,.5)); assertMapAt(.5,.5)
        local writes=mapView.writes
        mapView.size.w=0/0; assert(move_map(.2,.3) and mapView.writes==writes)
        mapView.size.w=1000; assert(move_map(0/0,.3) and mapView.writes==writes)
        assert(move_map(-.1,.3) and mapView.writes==writes)
        frame.anchor=3; assert(move_map(.2,.3) and mapView.writes==writes)
        frame.anchor=0; frame.size.h=0; assert(move_map(.2,.3) and mapView.writes==writes)
        frame.size.h=130; parent.scaleX=0; assert(move_map(.2,.3) and mapView.writes==writes)
        parent.scaleX=2; mapView.pos.x=math.huge; assert(move_map(.2,.3) and mapView.writes==writes)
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
        assert(move_map(.13,.78)); assertMapAt(.13,.78)
        itemView=makeView(5)
        gui.guiHudItemActionSliderUIObject=hudObject{getComponent=function() error('action slider unavailable') end}
        assert(not pcall(move_items,.1,0))
        assert(move_map(.1,.2)); assertMapAt(.1,.2) -- Item failure cannot block map.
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
