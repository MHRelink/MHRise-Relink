local source = assert(io.open(arg[1], 'rb')):read('*a'):match('R"lua%((.*)%)lua"')
assert(source)
local function object(fields)
    function fields:call(method) return assert(self[method], method)(self) end
    function fields:get_field(name) return self[name] end
    function fields:get_address() return self end
    return fields
end
local function position(x, y) return {x=x, y=y, z=0} end
local points = {{100, 0}, {70, 70}, {0, 100}, {-70, 70}, {-100, 0}, {-70, -70}, {0, -100}, {70, -70}}
local center = object{point=position(640, 360), ['get_GlobalPosition()']=function(self) return self.point end}
local children = {}
for i, point in ipairs(points) do
    children[i] = object{point=point, visible=true,
        ['get_GlobalPosition()']=function(self) return position(center.point.x+self.point[1], center.point.y+self.point[2]) end,
        ['get_ActualVisible()']=function(self) return self.visible end,
        ['get_Next()']=function(self) return self.next end}
    if i > 1 then children[i-1].next=children[i] end
end
local size = object{w=1280,h=720}
local view = object{['get_ScreenSize()']=function() return size end}
local component = object{['get_View()']=function() return view end}
local panel = object{visible=true,
    ['get_ActualVisible()']=function(self) return self.visible end,
    ['get_Component()']=function() return component end}
local hud = object{open=true, _CustomShortCirclePanel=panel, _CustomShortCircleButton=center,
    _CustomShortCircleItem=object{['get_Child()']=function() return children[1] end},
    ['isOpen()']=function(self) return self.open end}
local gui = object{['get_refGuiQuestHudCustomShortCircle()']=function() return hud end}
local option = object{mode=0,stick=0,
    ['getOperationShortcutState()']=function(self) return self.mode end,
    ['getL1andAnalogPadROperationState()']=function(self) return self.stick end}
sdk = {get_managed_singleton=function(name)
    return ({['snow.gui.GuiManager']=gui,['snow.gui.OptionManager']=option})[name]
end}
local read = assert(load(source))()
local function equal(expected, actual) assert(math.abs(expected-actual)<1e-6, tostring(actual)) end
local function check(x,y,rx,ry,mode)
    equal(.5,x); equal(.5,y); equal(125/1280,rx); equal(125/720,ry); assert(mode==option.mode)
end
check(read())
option.mode=1;check(read())
option.mode=2;assert(read()==nil);option.mode=0
option.stick=1;assert(read()==nil);option.stick=0
hud.open=false;assert(read()==nil);hud.open=true
panel.visible=false;assert(read()==nil);panel.visible=true
center.point=position(800,400)
local x,y,rx,ry=read(); equal(800/1280,x);equal(400/720,y);equal(125/1280,rx);equal(125/720,ry)
size.w=0;assert(read()==nil);size.w=1280
center.point.x=0/0;assert(read()==nil);center.point=position(640,360)
children[8].next=children[1];assert(read()==nil);children[8].next=nil
for i=1,6 do children[i].visible=false end
assert(read()==nil)
print('rise_radial_touch_test OK')
